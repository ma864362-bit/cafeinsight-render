package kr.cafeinsight.api.staff;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.cafeinsight.api.auth.AuthRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StaffService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final StaffRepository data;
    private final ObjectMapper mapper;

    public StaffService(StaffRepository data, ObjectMapper mapper) {
        this.data = data;
        this.mapper = mapper;
    }

    public Map<String, Object> overview(AuthRepository.Account actor, int days) {
        if (!"STAFF".equals(actor.role()) || actor.storeId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "직원 계정만 조회할 수 있습니다.");
        }
        if (days != 1 && days != 7 && days != 30) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 기간은 1일, 7일, 30일 중 선택하세요.");
        }
        long storeId = actor.storeId();
        StaffRepository.Store store = data.store(storeId);
        if (store == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "매장을 찾을 수 없습니다.");
        LocalDateTime now = LocalDateTime.now(SEOUL);
        LocalDate today = now.toLocalDate();
        LocalDate from = today.minusDays(days - 1L);
        StaffRepository.Totals totals = data.today(storeId, today);

        Map<LocalDate, StaffRepository.Daily> byDate = data.daily(storeId, from, today).stream()
                .collect(Collectors.toMap(StaffRepository.Daily::date, row -> row));
        List<Map<String, Object>> daily = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(today); date = date.plusDays(1)) {
            StaffRepository.Daily row = byDate.getOrDefault(date,
                    new StaffRepository.Daily(date, BigDecimal.ZERO, 0));
            daily.add(Map.of("date", date.toString(), "sales", row.sales(), "orderCount", row.orders()));
        }

        Map<Integer, StaffRepository.Hourly> byHour = data.hourly(storeId, today, now).stream()
                .collect(Collectors.toMap(StaffRepository.Hourly::hour, row -> row));
        List<Map<String, Object>> hourly = new ArrayList<>();
        for (int hour = 7; hour <= Math.min(now.getHour(), 22); hour++) {
            StaffRepository.Hourly row = byHour.getOrDefault(hour,
                    new StaffRepository.Hourly(hour, BigDecimal.ZERO, 0));
            hourly.add(Map.of("time", String.format("%02d:00", hour),
                    "sales", row.sales(), "orderCount", row.orders()));
        }

        List<Map<String, Object>> recent = new ArrayList<>();
        for (StaffRepository.Order order : data.recentOrders(storeId, today, now)) {
            recent.add(Map.of("id", order.id(),
                    "orderedAt", order.orderedAt().atZone(SEOUL).toOffsetDateTime().toString(),
                    "amount", order.amount(), "quantity", order.quantity(),
                    "menu", menuSummary(order.itemsJson())));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("store", Map.of("id", store.id(), "name", store.name(),
                "address", store.address(), "manager", store.manager(), "hours", store.hours()));
        result.put("today", Map.of("date", today.toString(), "sales", totals.sales(),
                "orderCount", totals.orders(), "averageOrder", totals.orders() == 0 ? BigDecimal.ZERO
                        : totals.sales().divide(BigDecimal.valueOf(totals.orders()), 0, RoundingMode.HALF_UP)));
        result.put("from", from.toString());
        result.put("to", today.toString());
        result.put("daily", daily);
        result.put("hourly", hourly);
        result.put("recentOrders", recent);
        return result;
    }

    private String menuSummary(Object rawJson) {
        try {
            String json = rawJson instanceof byte[] bytes
                    ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(rawJson);
            JsonNode items = mapper.readTree(json);
            List<String> labels = new ArrayList<>();
            for (JsonNode item : items) {
                String name = item.path("menu").asText("메뉴");
                int quantity = item.path("quantity").asInt(1);
                labels.add(name + " " + quantity + "개");
            }
            return String.join(", ", labels);
        } catch (Exception ignored) {
            return "메뉴 정보 없음";
        }
    }
}
