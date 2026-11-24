package kr.cafeinsight.api.order;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.cafeinsight.api.sales.DemoSalesHistorySeeder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** Controller-facing Model: prepares order responses and coordinates demo date alignment. */
@Service
public class OrderQueryService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final OrderRepository orders;
    private final ObjectMapper mapper;
    private final DemoOrderScheduler demoOrders;
    private final ObjectProvider<DemoSalesHistorySeeder> demoSalesHistory;

    public OrderQueryService(OrderRepository orders, ObjectMapper mapper, DemoOrderScheduler demoOrders,
                             ObjectProvider<DemoSalesHistorySeeder> demoSalesHistory) {
        this.orders = orders;
        this.mapper = mapper;
        this.demoOrders = demoOrders;
        this.demoSalesHistory = demoSalesHistory;
    }

    public Map<String, Object> alignDemoDate() {
        Map<String, Object> result = demoOrders.alignToVisitDate();
        DemoSalesHistorySeeder historySeeder = demoSalesHistory.getIfAvailable();
        if (historySeeder != null) historySeeder.seedRecentHistory();
        return result;
    }

    public Map<String, Object> listToday() {
        Date today = Date.valueOf(LocalDate.now(SEOUL));
        List<Map<String, Object>> responseOrders = new ArrayList<>();
        for (Map<String, Object> row : orders.findRecentDemoOrders(today)) {
            Map<String, Object> order = new LinkedHashMap<>();
            order.put("orderId", row.get("order_id"));
            order.put("storeId", String.valueOf(row.get("store_id")));
            order.put("storeName", row.get("store_name"));
            order.put("orderedAt", formatOrderedAt(row.get("ordered_at")));
            order.put("timeSlotCode", String.valueOf(row.get("time_slot")));
            order.put("timeBand", row.get("time_band"));
            order.put("items", readItems(row.get("items_json")));
            order.put("totalQuantity", row.get("total_quantity"));
            order.put("totalAmount", row.get("total_amount"));
            responseOrders.add(order);
        }

        List<Map<String, Object>> dailyStores = new ArrayList<>();
        java.math.BigDecimal todayTotalSales = java.math.BigDecimal.ZERO;
        for (Map<String, Object> row : orders.findDailyStoreSales(today)) {
            Map<String, Object> store = new LinkedHashMap<>();
            store.put("storeId", String.valueOf(row.get("store_id")));
            store.put("storeName", row.get("store_name"));
            store.put("todaySales", row.get("today_sales"));
            store.put("todayOrderCount", row.get("today_order_count"));
            dailyStores.add(store);
            todayTotalSales = todayTotalSales.add((java.math.BigDecimal) row.get("today_sales"));
        }

        int count = orders.countDemoOrders(today);
        int totalDemoOrders = demoOrders.getTotalOrders();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("orders", responseOrders);
        response.put("stores", dailyStores);
        response.put("todayTotalSales", todayTotalSales);
        response.put("today", today.toString());
        response.put("orderCount", count);
        response.put("totalDemoOrders", totalDemoOrders);
        response.put("completed", count >= totalDemoOrders);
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
        LocalDateTime orderedAt = value instanceof LocalDateTime dateTime
                ? dateTime
                : LocalDateTime.parse(String.valueOf(value).replace(' ', 'T'));
        return orderedAt.atZone(SEOUL).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
