package kr.cafeinsight.api.order;

import kr.cafeinsight.api.common.CommonCodeService;

import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ResourceLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class DemoOrderScheduler {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Map<String, BigDecimal> OLD_BULK_TOTALS = Map.of(
            "독립문역 1호점", new BigDecimal("1267000.00"),
            "망원시장점", new BigDecimal("1351000.00"),
            "강남역점", new BigDecimal("1302000.00"));

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ResourceLoader resourceLoader;
    private final TransactionTemplate transactions;
    private final CommonCodeService commonCodes;
    @Value("${app.demo-orders.enabled:true}")
    private boolean demoOrdersEnabled;
    private final List<JsonNode> orders = new ArrayList<>();
    private int nextOrderIndex;
    private java.time.LocalDate alignedDate;
    private boolean legacySeedChecked;

    public DemoOrderScheduler(JdbcTemplate jdbc, ObjectMapper mapper,
                              ResourceLoader resourceLoader,
                              PlatformTransactionManager transactionManager,
                              CommonCodeService commonCodes) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.resourceLoader = resourceLoader;
        this.transactions = new TransactionTemplate(transactionManager);
        this.commonCodes = commonCodes;
        loadDemoOrders();
    }

    private void loadDemoOrders() {
        try (InputStream input = resourceLoader.getResource("classpath:realtime_orders.json").getInputStream()) {
            JsonNode root = mapper.readTree(input);
            root.path("orders").forEach(orders::add);
        } catch (Exception exception) {
            throw new IllegalStateException("주문 시연 데이터를 읽지 못했습니다.", exception);
        }
    }

    public int getTotalOrders() {
        return orders.size();
    }

    // 설정된 간격으로 현재 시각에 도달한 시연 주문만 DB에 저장합니다.
    @Scheduled(fixedDelayString = "${app.demo-orders.interval-ms:1000}")
    public synchronized void insertNextOrder() {
        if (!demoOrdersEnabled) return;
        if (orders.isEmpty()) return;
        if (!java.time.LocalDate.now(SEOUL).equals(alignedDate)) alignToVisitDate();

        if (!legacySeedChecked) {
            transactions.executeWithoutResult(status -> removeOldBulkDemoRows());
            legacySeedChecked = true;
        }

        while (nextOrderIndex < orders.size()) {
            JsonNode order = orders.get(nextOrderIndex);
            String orderId = order.path("orderId").asText();
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM SALES_ORDERS WHERE order_id = ?", Integer.class, orderId);
            if (exists != null && exists > 0) {
                nextOrderIndex++;
                continue;
            }

            List<Long> storeIds = jdbc.query("""
                    SELECT store_id FROM STORES
                    WHERE store_name = ? AND status <> 'DELETED'
                    ORDER BY store_id LIMIT 1
                    """, (rs, rowNum) -> rs.getLong("store_id"), order.path("storeName").asText());
            if (storeIds.isEmpty()) {
                // 매장이 없으면 그 주문은 건너뛰고 다음 시연 주문으로 진행합니다.
                nextOrderIndex++;
                continue;
            }

            long storeId = storeIds.get(0);
            // 원본의 시간대는 유지하고 날짜만 한국 기준 오늘로 맞춥니다.
            LocalDateTime orderedAt = OffsetDateTime.parse(order.path("orderedAt").asText())
                    .atZoneSameInstant(SEOUL).toLocalDateTime().with(java.time.LocalDate.now(SEOUL));
            if (orderedAt.isAfter(LocalDateTime.now(SEOUL))) return;
            String timeSlot = commonCodes.findTimeSlotCode(orderedAt.getHour());
            transactions.executeWithoutResult(status -> saveOrder(order, storeId, orderedAt, timeSlot));
            nextOrderIndex++;
            return;
        }
    }

    // 사이트 방문 시 현재 시각까지의 시연 주문을 먼저 채우고 미래 주문은 대기시킵니다.
    // 이전 방문에서 저장된 오늘의 미래 주문은 집계에서 빼고 제거합니다.
    public synchronized Map<String, Object> alignToVisitDate() {
        java.time.LocalDate today = java.time.LocalDate.now(SEOUL);
        LocalDateTime now = LocalDateTime.now(SEOUL);
        SyncResult result = transactions.execute(tx -> {
            if (orders.isEmpty()) return new SyncResult(0, 0, 0);
            Map<String, java.time.LocalTime> originalTimes = new LinkedHashMap<>();
            for (JsonNode order : orders) {
                originalTimes.put(order.path("orderId").asText(),
                        OffsetDateTime.parse(order.path("orderedAt").asText())
                                .atZoneSameInstant(SEOUL).toLocalTime());
            }
            String placeholders = String.join(",", java.util.Collections.nCopies(originalTimes.size(), "?"));
            List<DemoRow> stored = jdbc.query(
                    "SELECT order_id, store_id, ordered_at, time_slot, total_amount FROM SALES_ORDERS "
                    + "WHERE order_id IN (" + placeholders + ") ORDER BY order_id FOR UPDATE",
                    (rs, rowNum) -> new DemoRow(rs.getString("order_id"), rs.getLong("store_id"),
                            rs.getObject("ordered_at", LocalDateTime.class), rs.getString("time_slot"),
                            rs.getBigDecimal("total_amount")), originalTimes.keySet().toArray());
            Map<DemoDay, BigDecimal> dayAmounts = new LinkedHashMap<>();
            Map<DemoDay, Integer> dayCounts = new LinkedHashMap<>();
            Map<DemoSlot, BigDecimal> slotAmounts = new LinkedHashMap<>();
            List<DemoRow> changed = new ArrayList<>();
            List<DemoRow> futureRowsToRemove = new ArrayList<>();
            for (DemoRow row : stored) {
                LocalDateTime target = today.atTime(originalTimes.get(row.id()));
                String code = commonCodes.findTimeSlotCode(target.getHour());
                if (target.isAfter(now)) {
                    futureRowsToRemove.add(row);
                    DemoDay oldDay = new DemoDay(row.storeId(), row.at().toLocalDate());
                    dayAmounts.merge(oldDay, row.amount().negate(), BigDecimal::add);
                    dayCounts.merge(oldDay, -1, Integer::sum);
                    slotAmounts.merge(new DemoSlot(oldDay, row.slot()), row.amount().negate(), BigDecimal::add);
                    continue;
                }
                if (row.at().equals(target) && row.slot().equals(code)) continue;
                changed.add(row);
                DemoDay oldDay = new DemoDay(row.storeId(), row.at().toLocalDate());
                DemoDay newDay = new DemoDay(row.storeId(), today);
                dayAmounts.merge(oldDay, row.amount().negate(), BigDecimal::add);
                dayAmounts.merge(newDay, row.amount(), BigDecimal::add);
                dayCounts.merge(oldDay, -1, Integer::sum);
                dayCounts.merge(newDay, 1, Integer::sum);
                slotAmounts.merge(new DemoSlot(oldDay, row.slot()), row.amount().negate(), BigDecimal::add);
                slotAmounts.merge(new DemoSlot(newDay, code), row.amount(), BigDecimal::add);
            }
            Map<DemoDay, Long> saleIds = new LinkedHashMap<>();
            for (Map.Entry<DemoDay, BigDecimal> entry : dayAmounts.entrySet()) {
                DemoDay day = entry.getKey();
                int count = dayCounts.get(day);
                BigDecimal amount = entry.getValue();
                if (amount.signum() == 0 && count == 0) continue;

                boolean subtracting = amount.signum() < 0 || count < 0;
                List<Map<String, Object>> existingSales = jdbc.queryForList("""
                        SELECT sale_id, total_sales, order_count FROM SALES
                        WHERE store_id=? AND sale_date=? FOR UPDATE
                        """, day.storeId(), Date.valueOf(day.date()));
                if (existingSales.isEmpty()) {
                    // 미래로 잡힌 주문이 SALES에 집계되지 않은 날짜에 있으면
                    // 주문 상세만 정리하고 존재하지 않는 일별 합계에서는 차감하지 않습니다.
                    if (subtracting) continue;
                    jdbc.update("""
                            INSERT INTO SALES (store_id,sale_date,total_sales,order_count) VALUES (?,?,0,0)
                            ON DUPLICATE KEY UPDATE sale_id = sale_id
                            """, day.storeId(), Date.valueOf(day.date()));
                    existingSales = jdbc.queryForList("""
                            SELECT sale_id, total_sales, order_count FROM SALES
                            WHERE store_id=? AND sale_date=? FOR UPDATE
                            """, day.storeId(), Date.valueOf(day.date()));
                }
                Map<String, Object> existingSale = existingSales.get(0);
                Long saleId = ((Number) existingSale.get("sale_id")).longValue();
                BigDecimal currentSales = (BigDecimal) existingSale.get("total_sales");
                int currentOrders = ((Number) existingSale.get("order_count")).intValue();
                if (subtracting && (currentSales.add(amount).signum() < 0 || currentOrders + count < 0)) {
                    // SALES에 반영되지 않은 주문 상세는 차감하면 합계가 음수가 됩니다.
                    continue;
                }
                saleIds.put(day, saleId);
                int updated = jdbc.update("""
                        UPDATE SALES SET total_sales=total_sales+?, order_count=order_count+?
                        WHERE sale_id=? AND total_sales+? >= 0 AND order_count+? >= 0
                        """, amount, count, saleId, amount, count);
                if (updated != 1) throw new IllegalStateException("시연 주문과 일별 매출 합계가 일치하지 않습니다.");
            }
            for (Map.Entry<DemoSlot, BigDecimal> entry : slotAmounts.entrySet()) {
                if (entry.getValue().signum() == 0) continue;
                DemoSlot slot = entry.getKey();
                Long saleId = saleIds.get(slot.day());
                if (saleId == null && entry.getValue().signum() < 0) continue;
                if (saleId == null) throw new IllegalStateException("시간대별 매출의 일별 매출 행을 찾지 못했습니다.");
                if (entry.getValue().signum() < 0) {
                    List<BigDecimal> existingHourly = jdbc.query("""
                            SELECT sales_amount FROM SALES_HOURLY
                            WHERE sale_id=? AND time_slot=? FOR UPDATE
                            """, (rs, rowNum) -> rs.getBigDecimal("sales_amount"), saleId, slot.code());
                    if (existingHourly.isEmpty() || existingHourly.get(0).add(entry.getValue()).signum() < 0) {
                        // 기존 시간대 합계에 포함되지 않은 주문 상세는 차감하지 않습니다.
                        continue;
                    }
                }
                jdbc.update("""
                        INSERT INTO SALES_HOURLY (sale_id,time_slot,sales_amount) VALUES (?,?,0)
                        ON DUPLICATE KEY UPDATE hourly_id = hourly_id
                        """, saleId, slot.code());
                int updated = jdbc.update("""
                        UPDATE SALES_HOURLY SET sales_amount=sales_amount+?
                        WHERE sale_id=? AND time_slot=? AND sales_amount+? >= 0
                        """, entry.getValue(), saleId, slot.code(), entry.getValue());
                if (updated != 1) throw new IllegalStateException("시연 주문과 시간대별 매출 합계가 일치하지 않습니다.");
            }
            for (DemoRow row : changed) {
                LocalDateTime target = today.atTime(originalTimes.get(row.id()));
                jdbc.update("UPDATE SALES_ORDERS SET ordered_at=?,time_slot=? WHERE order_id=?",
                        target, commonCodes.findTimeSlotCode(target.getHour()), row.id());
            }
            for (DemoRow row : futureRowsToRemove) {
                jdbc.update("DELETE FROM SALES_ORDERS WHERE order_id=?", row.id());
            }

            java.util.Set<String> existingIds = new java.util.HashSet<>();
            for (DemoRow row : stored) {
                if (!futureRowsToRemove.contains(row)) existingIds.add(row.id());
            }
            Map<String, Long> storeIdCache = new LinkedHashMap<>();
            List<PendingDemoOrder> dueOrders = new ArrayList<>();
            int pendingOrders = 0;
            for (JsonNode order : orders) {
                String orderId = order.path("orderId").asText();
                LocalDateTime target = today.atTime(originalTimes.get(orderId));
                if (target.isAfter(now)) {
                    pendingOrders++;
                    continue;
                }
                if (existingIds.contains(orderId)) continue;

                String storeName = order.path("storeName").asText();
                Long storeId = storeIdCache.get(storeName);
                if (storeId == null) {
                    List<Long> storeIds = jdbc.query("""
                            SELECT store_id FROM STORES
                            WHERE store_name = ? AND status <> 'DELETED'
                            ORDER BY store_id LIMIT 1
                            """, (rs, rowNum) -> rs.getLong("store_id"), storeName);
                    if (storeIds.isEmpty()) continue;
                    storeId = storeIds.get(0);
                    storeIdCache.put(storeName, storeId);
                }
                String timeSlot = commonCodes.findTimeSlotCode(target.getHour());
                dueOrders.add(new PendingDemoOrder(order, storeId, target, timeSlot));
            }
            saveOrders(dueOrders);
            return new SyncResult(dueOrders.size(), pendingOrders, futureRowsToRemove.size());
        });
        SyncResult safeResult = result == null ? new SyncResult(0, 0, 0) : result;
        alignedDate = today;
        nextOrderIndex = 0;
        return Map.of("date", today.toString(), "loadedOrders", safeResult.loadedOrders(),
                "pendingOrders", safeResult.pendingOrders(), "removedFutureOrders", safeResult.removedFutureOrders());
    }

    private record SyncResult(int loadedOrders, int pendingOrders, int removedFutureOrders) {}
    private record PendingDemoOrder(JsonNode order, long storeId, LocalDateTime at, String slot) {}
    private record DemoDay(long storeId, java.time.LocalDate date) {}
    private record DemoSlot(DemoDay day, String code) {}
    private record DemoRow(String id, long storeId, LocalDateTime at, String slot, BigDecimal amount) {}

    // 방문 시 밀린 주문은 JDBC 묶음 저장 후 매출 합계를 매장·시간대별로 한 번씩 반영합니다.
    private void saveOrders(List<PendingDemoOrder> pendingOrders) {
        if (pendingOrders.isEmpty()) return;
        List<Object[]> batchArguments = new ArrayList<>(pendingOrders.size());
        Map<DemoDay, BigDecimal> dayAmounts = new LinkedHashMap<>();
        Map<DemoDay, Integer> dayCounts = new LinkedHashMap<>();
        Map<DemoSlot, BigDecimal> slotAmounts = new LinkedHashMap<>();

        try {
            for (PendingDemoOrder pending : pendingOrders) {
                JsonNode order = pending.order();
                BigDecimal amount = order.path("totalAmount").decimalValue();
                batchArguments.add(new Object[] {
                        order.path("orderId").asText(), pending.storeId(), pending.at(),
                        pending.slot(), mapper.writeValueAsString(order.path("items")),
                        order.path("totalQuantity").asInt(), amount
                });

                DemoDay day = new DemoDay(pending.storeId(), pending.at().toLocalDate());
                dayAmounts.merge(day, amount, BigDecimal::add);
                dayCounts.merge(day, 1, Integer::sum);
                slotAmounts.merge(new DemoSlot(day, pending.slot()), amount, BigDecimal::add);
            }
        } catch (Exception exception) {
            throw new IllegalStateException("시연 주문 정보를 준비하지 못했습니다.", exception);
        }

        jdbc.batchUpdate("""
                INSERT INTO SALES_ORDERS
                  (order_id, store_id, ordered_at, time_slot, items_json, total_quantity, total_amount)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, batchArguments);

        for (Map.Entry<DemoDay, BigDecimal> entry : dayAmounts.entrySet()) {
            DemoDay day = entry.getKey();
            jdbc.update("""
                    INSERT INTO SALES (store_id, sale_date, total_sales, order_count)
                    VALUES (?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE
                      total_sales = total_sales + VALUES(total_sales),
                      order_count = order_count + VALUES(order_count)
                    """, day.storeId(), Date.valueOf(day.date()), entry.getValue(), dayCounts.get(day));
        }

        for (Map.Entry<DemoSlot, BigDecimal> entry : slotAmounts.entrySet()) {
            DemoSlot slot = entry.getKey();
            jdbc.update("""
                    INSERT INTO SALES_HOURLY (sale_id, time_slot, sales_amount)
                    SELECT sale_id, ?, ? FROM SALES WHERE store_id = ? AND sale_date = ?
                    ON DUPLICATE KEY UPDATE sales_amount = sales_amount + VALUES(sales_amount)
                    """, slot.code(), entry.getValue(), slot.day().storeId(), Date.valueOf(slot.day().date()));
        }
    }

    private void saveOrder(JsonNode order, long storeId, LocalDateTime orderedAt, String timeSlot) {
        String orderId = order.path("orderId").asText();
        BigDecimal amount = order.path("totalAmount").decimalValue();
        Date saleDate = Date.valueOf(orderedAt.toLocalDate());
        try {
            jdbc.update("""
                    INSERT INTO SALES_ORDERS
                      (order_id, store_id, ordered_at, time_slot, items_json,
                       total_quantity, total_amount)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, orderId, storeId, orderedAt, timeSlot,
                    mapper.writeValueAsString(order.path("items")),
                    order.path("totalQuantity").asInt(), amount);
        } catch (Exception exception) {
            throw new IllegalStateException("주문을 DB에 저장하지 못했습니다: " + orderId, exception);
        }

        jdbc.update("""
                INSERT INTO SALES (store_id, sale_date, total_sales, order_count)
                VALUES (?, ?, ?, 1)
                ON DUPLICATE KEY UPDATE
                    total_sales = total_sales + VALUES(total_sales),
                    order_count = order_count + 1
                """, storeId, saleDate, amount);

        Long saleId = jdbc.queryForObject(
                "SELECT sale_id FROM SALES WHERE store_id = ? AND sale_date = ?",
                Long.class, storeId, saleDate);
        jdbc.update("""
                INSERT INTO SALES_HOURLY (sale_id, time_slot, sales_amount)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE sales_amount = sales_amount + VALUES(sales_amount)
                """, saleId, timeSlot, amount);
    }

    // 이전에 합계만 한 번에 넣은 시연 데이터가 있으면 정확히 그 행만 초기화합니다.
    private void removeOldBulkDemoRows() {
        Date today = Date.valueOf(LocalDateTime.now(SEOUL).toLocalDate());
        for (Map.Entry<String, BigDecimal> expected : OLD_BULK_TOTALS.entrySet()) {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT sa.sale_id, sa.store_id, sa.total_sales, sa.order_count
                    FROM SALES sa JOIN STORES s ON s.store_id = sa.store_id
                    WHERE s.store_name = ? AND sa.sale_date = ?
                    """, expected.getKey(), today);
            for (Map<String, Object> row : rows) {
                BigDecimal total = (BigDecimal) row.get("total_sales");
                int count = ((Number) row.get("order_count")).intValue();
                if (count != 100 || total.compareTo(expected.getValue()) != 0) continue;

                long saleId = ((Number) row.get("sale_id")).longValue();
                long alreadyStreamed = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM SALES_ORDERS WHERE store_id = ? AND DATE(ordered_at) = ?",
                        Long.class, row.get("store_id"), today);
                if (alreadyStreamed > 0) continue;
                BigDecimal hourlyTotal = jdbc.queryForObject(
                        "SELECT COALESCE(SUM(sales_amount), 0) FROM SALES_HOURLY WHERE sale_id = ?",
                        BigDecimal.class, saleId);
                if (hourlyTotal != null && hourlyTotal.compareTo(expected.getValue()) == 0) {
                    jdbc.update("DELETE FROM SALES_HOURLY WHERE sale_id = ?", saleId);
                    jdbc.update("UPDATE SALES SET total_sales = 0, order_count = 0 WHERE sale_id = ?", saleId);
                }
            }
        }
    }

}
