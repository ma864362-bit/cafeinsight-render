package kr.cafeinsight.api.order;

import java.sql.Timestamp;
import java.sql.Date;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import kr.cafeinsight.api.sales.DemoSalesHistorySeeder;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    private final DemoOrderScheduler demoOrders;
    private final ObjectProvider<DemoSalesHistorySeeder> demoSalesHistory;

    public OrderController(JdbcTemplate jdbc, ObjectMapper mapper, DemoOrderScheduler demoOrders,
                           ObjectProvider<DemoSalesHistorySeeder> demoSalesHistory) {
        this.demoOrders = demoOrders;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.demoSalesHistory = demoSalesHistory;
    }

    @PostMapping("/demo-date")
    public Map<String, Object> alignDemoDate() {
        Map<String, Object> result = demoOrders.alignToVisitDate();
        DemoSalesHistorySeeder historySeeder = demoSalesHistory.getIfAvailable();
        if (historySeeder != null) historySeeder.seedRecentHistory();
        return result;
    }

    @GetMapping
    public Map<String, Object> list() {
        Date today = Date.valueOf(LocalDate.now(SEOUL));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT o.order_id, o.store_id, s.store_name, o.ordered_at, o.time_slot,
                       time_code.code_name AS time_band,
                       o.items_json, o.total_quantity, o.total_amount
                FROM SALES_ORDERS o
                JOIN STORES s ON s.store_id = o.store_id
                JOIN COMMON_CODES time_code
                  ON time_code.group_code = 'TIME_SLOT'
                 AND time_code.code = o.time_slot
                 AND time_code.is_active = 1
                WHERE o.order_id LIKE 'ORD-20261028-ST-%'
                  AND DATE(o.ordered_at) = ?
                ORDER BY o.ordered_at DESC
                LIMIT 20
                """, today);

        List<Map<String, Object>> orders = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> order = new LinkedHashMap<>();
            order.put("orderId", row.get("order_id"));
            order.put("storeId", String.valueOf(row.get("store_id")));
            order.put("storeName", row.get("store_name"));
            order.put("orderedAt", formatOrderedAt(row.get("ordered_at")));
            String timeSlotCode = String.valueOf(row.get("time_slot"));
            order.put("timeSlotCode", timeSlotCode);
            order.put("timeBand", row.get("time_band"));
            order.put("items", readItems(row.get("items_json")));
            order.put("totalQuantity", row.get("total_quantity"));
            order.put("totalAmount", row.get("total_amount"));
            orders.add(order);
        }

        List<Map<String, Object>> storeRows = jdbc.queryForList("""
                SELECT s.store_id, s.store_name,
                       COALESCE(SUM(sa.total_sales), 0) AS today_sales,
                       COALESCE(SUM(sa.order_count), 0) AS today_order_count
                FROM STORES s
                LEFT JOIN SALES sa ON sa.store_id = s.store_id AND sa.sale_date = ?
                WHERE s.status <> 'DELETED'
                GROUP BY s.store_id, s.store_name
                ORDER BY s.store_id
                """, today);

        List<Map<String, Object>> dailyStores = new ArrayList<>();
        java.math.BigDecimal todayTotalSales = java.math.BigDecimal.ZERO;
        for (Map<String, Object> row : storeRows) {
            Map<String, Object> store = new LinkedHashMap<>();
            store.put("storeId", String.valueOf(row.get("store_id")));
            store.put("storeName", row.get("store_name"));
            store.put("todaySales", row.get("today_sales"));
            store.put("todayOrderCount", row.get("today_order_count"));
            dailyStores.add(store);
            todayTotalSales = todayTotalSales.add((java.math.BigDecimal) row.get("today_sales"));
        }

        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM SALES_ORDERS
                WHERE order_id LIKE 'ORD-20261028-ST-%' AND DATE(ordered_at) = ?
                """, Integer.class, today);
        int totalDemoOrders = demoOrders.getTotalOrders();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("orders", orders);
        response.put("stores", dailyStores);
        response.put("todayTotalSales", todayTotalSales);
        response.put("today", today.toString());
        response.put("orderCount", count == null ? 0 : count);
        response.put("totalDemoOrders", totalDemoOrders);
        response.put("completed", count != null && count >= totalDemoOrders);
        return response;
    }

    private List<Map<String, Object>> readItems(Object rawJson) {
        try {
            String json = rawJson instanceof byte[] bytes
                    ? new String(bytes, StandardCharsets.UTF_8)
                    : String.valueOf(rawJson);
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            throw new IllegalStateException("주문 메뉴 정보를 읽지 못했습니다.", exception);
        }
    }

    private String formatOrderedAt(Object value) {
        LocalDateTime orderedAt;
        if (value instanceof Timestamp timestamp) {
            orderedAt = timestamp.toLocalDateTime();
        } else if (value instanceof LocalDateTime dateTime) {
            orderedAt = dateTime;
        } else {
            orderedAt = LocalDateTime.parse(String.valueOf(value).replace(' ', 'T'));
        }
        return orderedAt.atZone(SEOUL).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
