package kr.cafeinsight.api.notification;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import kr.cafeinsight.api.order.DemoOrderScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DB_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final DemoOrderScheduler demoOrders;
    private LocalDate lastAlignedDate;
    private int lastAlignedHour = -1;

    public NotificationService(JdbcTemplate jdbc, DemoOrderScheduler demoOrders) {
        this.jdbc = jdbc;
        this.demoOrders = demoOrders;
    }

    // 기존 로컬 MySQL과 Render의 TiDB 모두 첫 실행 때 알림 표를 준비합니다.
    @EventListener(ApplicationReadyEvent.class)
    public void prepareTable() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS NOTIFICATIONS (
                    notification_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    store_id BIGINT NOT NULL,
                    period_start DATETIME NOT NULL,
                    period_end DATETIME NOT NULL,
                    previous_sales DECIMAL(15,2) NOT NULL,
                    current_sales DECIMAL(15,2) NOT NULL,
                    change_percent DECIMAL(8,2) NOT NULL,
                    direction VARCHAR(10) NOT NULL,
                    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    read_at DATETIME NULL,
                    CONSTRAINT fk_notifications_store FOREIGN KEY (store_id) REFERENCES STORES(store_id),
                    UNIQUE KEY uq_notifications_store_period (store_id, period_end),
                    INDEX idx_notifications_recent (period_end, notification_id)
                )
                """);
        try {
            catchUp();
        } catch (RuntimeException exception) {
            // 서버는 계속 실행하고, 다음 예약 실행 또는 사이트 요청에서 다시 시도합니다.
            LOG.warn("한 시간 매출 알림을 시작할 때 채우지 못했습니다. 다음 요청에서 재시도합니다.", exception);
        }
    }

    // 09:00부터 23:00까지, 방금 끝난 한 시간과 직전 한 시간을 비교합니다.
    @Scheduled(cron = "0 0 * * * *", zone = "Asia/Seoul")
    public void scheduledCheck() {
        catchUp();
    }

    // 무료 서버가 잠들어 있었어도 접속 후 오늘의 빠진 구간을 채웁니다.
    public synchronized void catchUp() {
        LocalDateTime now = LocalDateTime.now(SEOUL);
        LocalDate today = now.toLocalDate();
        int finalHour = Math.min(now.getHour(), 23);
        if (finalHour < 9) return;

        if (!today.equals(lastAlignedDate) || finalHour != lastAlignedHour) {
            demoOrders.alignToVisitDate();
            lastAlignedDate = today;
            lastAlignedHour = finalHour;
        }
        // 빈 구간은 주문이 뒤늦게 저장될 수 있으므로 다음 조회에서도 다시 확인합니다.
        // 알림 표의 고유 키가 이미 생성한 알림의 중복 저장을 막습니다.
        for (int endHour = 9; endHour <= finalHour; endHour++) {
            createForHour(today.atTime(endHour - 1, 0), today.atTime(endHour, 0));
        }
    }

    private void createForHour(LocalDateTime start, LocalDateTime end) {
        int previousHour = start.getHour() - 1;
        int currentHour = start.getHour();
        List<Map<String, Object>> stores = jdbc.queryForList("""
                SELECT s.store_id, s.store_name,
                       COALESCE(SUM(CASE WHEN HOUR(o.ordered_at) = ?
                           THEN o.total_amount ELSE 0 END), 0) AS previous_sales,
                       COALESCE(SUM(CASE WHEN HOUR(o.ordered_at) = ?
                           THEN o.total_amount ELSE 0 END), 0) AS current_sales
                FROM STORES s
                LEFT JOIN SALES_ORDERS o ON o.store_id = s.store_id
                    AND DATE(o.ordered_at) = ?
                    AND HOUR(o.ordered_at) IN (?, ?)
                WHERE s.status <> 'DELETED'
                GROUP BY s.store_id, s.store_name
                ORDER BY s.store_id
                """, previousHour, currentHour, start.toLocalDate().toString(),
                previousHour, currentHour);

        for (Map<String, Object> store : stores) {
            BigDecimal previous = (BigDecimal) store.get("previous_sales");
            BigDecimal current = (BigDecimal) store.get("current_sales");
            if (previous.signum() == 0 || current.signum() == 0 || previous.compareTo(current) == 0) continue;
            BigDecimal percent = current.subtract(previous)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(previous, 2, RoundingMode.HALF_UP);
            jdbc.update("""
                    INSERT INTO NOTIFICATIONS
                        (store_id, period_start, period_end, previous_sales,
                         current_sales, change_percent, direction)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE notification_id = notification_id
                    """, store.get("store_id"), start.format(DB_DATE_TIME), end.format(DB_DATE_TIME),
                    previous, current, percent, percent.signum() > 0 ? "INCREASE" : "DECREASE");
        }
    }

    public Map<String, Object> list() {
        catchUp();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT n.notification_id, n.store_id, s.store_name, n.period_start,
                       n.period_end, n.previous_sales, n.current_sales,
                       n.change_percent, n.direction, n.read_at
                FROM NOTIFICATIONS n
                JOIN STORES s ON s.store_id = n.store_id
                ORDER BY n.period_end DESC, n.notification_id DESC
                LIMIT 200
                """);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            LocalDateTime start = asLocalDateTime(row.get("period_start"));
            LocalDateTime end = asLocalDateTime(row.get("period_end"));
            BigDecimal percent = (BigDecimal) row.get("change_percent");
            boolean increased = percent.signum() > 0;
            String direction = increased ? "증가" : "감소";
            String name = (String) row.get("store_name");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.get("notification_id"));
            item.put("storeId", row.get("store_id"));
            item.put("title", name + " 한 시간 매출 " + direction);
            item.put("detail", start.format(CLOCK) + "~" + end.format(CLOCK) + " "
                    + won((BigDecimal) row.get("current_sales")) + "원 · 이전 한 시간 "
                    + won((BigDecimal) row.get("previous_sales")) + "원 대비 "
                    + percent.abs().stripTrailingZeros().toPlainString() + "% " + direction);
            item.put("time", end.format(DATE_TIME) + " 기준");
            item.put("type", "매출");
            item.put("read", row.get("read_at") != null);
            items.add(item);
        }
        Long unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM NOTIFICATIONS WHERE read_at IS NULL", Long.class);
        return Map.of("notifications", items, "unreadCount", unread == null ? 0 : unread);
    }

    public void markRead(long id) {
        jdbc.update("UPDATE NOTIFICATIONS SET read_at = NOW() WHERE notification_id = ? AND read_at IS NULL", id);
    }

    public void markAllRead() {
        jdbc.update("UPDATE NOTIFICATIONS SET read_at = NOW() WHERE read_at IS NULL");
    }

    private String won(BigDecimal amount) {
        return NumberFormat.getIntegerInstance(Locale.KOREA).format(amount);
    }

    private LocalDateTime asLocalDateTime(Object value) {
        return value instanceof LocalDateTime dateTime
                ? dateTime : ((Timestamp) value).toLocalDateTime();
    }
}
