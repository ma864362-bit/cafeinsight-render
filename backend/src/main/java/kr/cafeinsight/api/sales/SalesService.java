package kr.cafeinsight.api.sales;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SalesService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;

    public SalesService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Sales orders accumulated through the same clock time on each date. */
    public List<Map<String, Object>> findOrderTotalsByDate(LocalDate from, LocalDate to,
                                                            java.time.LocalTime cutoff, String storeId) {
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        if (from.isAfter(to) || days > 366) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "주문 이력 조회 기간은 1일부터 366일까지 선택할 수 있습니다.");
        }
        String sql = """
                SELECT DATE(o.ordered_at) AS sale_date,
                       SUM(o.total_amount) AS total_sales,
                       COUNT(*) AS order_count
                FROM SALES_ORDERS o
                JOIN STORES s ON s.store_id = o.store_id
                WHERE s.status <> 'DELETED'
                  AND DATE(o.ordered_at) BETWEEN ? AND ?
                  AND TIME(o.ordered_at) <= ?
                %s
                GROUP BY DATE(o.ordered_at)
                ORDER BY DATE(o.ordered_at)
                """;
        java.sql.Time time = java.sql.Time.valueOf(cutoff);
        if (storeId == null || storeId.isBlank() || "all".equalsIgnoreCase(storeId)) {
            return jdbc.query(String.format(sql, ""), (rs, rowNum) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", rs.getDate("sale_date").toLocalDate().toString());
                row.put("sales", asDecimal(rs.getObject("total_sales")));
                row.put("orderCount", rs.getLong("order_count"));
                return row;
            }, Date.valueOf(from), Date.valueOf(to), time);
        }
        long selectedId;
        try { selectedId = Long.parseLong(storeId); }
        catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "매장 번호가 올바르지 않습니다.");
        }
        return jdbc.query(String.format(sql, "AND o.store_id = ?"), (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", rs.getDate("sale_date").toLocalDate().toString());
            row.put("sales", asDecimal(rs.getObject("total_sales")));
            row.put("orderCount", rs.getLong("order_count"));
            return row;
        }, Date.valueOf(from), Date.valueOf(to), time, selectedId);
    }

    public Map<String, Object> findSummary(LocalDate from, LocalDate to) {
        long dayCount = ChronoUnit.DAYS.between(from, to) + 1;
        if (from.isAfter(to) || dayCount > 366) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 기간은 1일부터 366일까지 선택할 수 있습니다.");
        }

        // 오늘은 아직 매출이 쌓이는 중이므로 변화율에서는 오늘과 직전 기간의 대응 날짜를 제외합니다.
        boolean includesToday = to.equals(LocalDate.now(SEOUL));
        long comparisonDays = dayCount - (includesToday ? 1 : 0);
        LocalDate comparisonTo = includesToday ? to.minusDays(1) : to;
        LocalDate previousFrom = from.minusDays(dayCount);
        LocalDate previousTo = previousFrom.plusDays(comparisonDays - 1);
        List<Map<String, Object>> storeRows = jdbc.queryForList("""
                SELECT s.store_id, s.store_name, s.store_address,
                       area_code.code_name AS area_type,
                       COALESCE(SUM(sa.total_sales), 0) AS total_sales,
                       COALESCE(SUM(sa.order_count), 0) AS order_count
                FROM STORES s
                JOIN COMMON_CODES area_code
                  ON area_code.group_code = 'AREA_TYPE'
                 AND area_code.code = s.area_type
                 AND area_code.is_active = 1
                LEFT JOIN SALES sa ON sa.store_id = s.store_id
                    AND sa.sale_date BETWEEN ? AND ?
                WHERE s.status <> 'DELETED'
                GROUP BY s.store_id, s.store_name, s.store_address, area_code.code_name
                ORDER BY s.store_id
                """, Date.valueOf(from), Date.valueOf(to));

        Map<Long, StoreTotals> totalsByStore = new LinkedHashMap<>();
        for (Map<String, Object> row : storeRows) {
            long storeId = ((Number) row.get("store_id")).longValue();
            totalsByStore.put(storeId, new StoreTotals(
                    storeId,
                    (String) row.get("store_name"),
                    (String) row.get("store_address"),
                    (String) row.get("area_type"),
                    asDecimal(row.get("total_sales")),
                    ((Number) row.get("order_count")).longValue()));
        }

        Map<Long, Map<LocalDate, DailyTotals>> dailyByStore = new LinkedHashMap<>();
        List<Map<String, Object>> dailyRows = jdbc.queryForList("""
                SELECT sa.store_id, sa.sale_date, SUM(sa.total_sales) AS total_sales,
                       SUM(sa.order_count) AS order_count
                FROM SALES sa
                JOIN STORES s ON s.store_id = sa.store_id
                WHERE s.status <> 'DELETED' AND sa.sale_date BETWEEN ? AND ?
                GROUP BY sa.store_id, sa.sale_date
                ORDER BY sa.sale_date
                """, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : dailyRows) {
            long storeId = ((Number) row.get("store_id")).longValue();
            LocalDate date = ((Date) row.get("sale_date")).toLocalDate();
            long orders = ((Number) row.get("order_count")).longValue();
            dailyByStore.computeIfAbsent(storeId, ignored -> new LinkedHashMap<>())
                    .put(date, new DailyTotals(asDecimal(row.get("total_sales")), orders));
        }

        Map<Long, List<Map<String, Object>>> hourlyByStore = new LinkedHashMap<>();
        List<Map<String, Object>> storeHourlyRows = jdbc.queryForList("""
                SELECT sa.store_id, sh.time_slot, time_code.code_name AS time_slot_name,
                       time_code.sort_order, SUM(sh.sales_amount) AS total_sales
                FROM SALES_HOURLY sh
                JOIN SALES sa ON sa.sale_id = sh.sale_id
                JOIN STORES s ON s.store_id = sa.store_id
                JOIN COMMON_CODES time_code
                  ON time_code.group_code = 'TIME_SLOT'
                 AND time_code.code = sh.time_slot
                 AND time_code.is_active = 1
                WHERE s.status <> 'DELETED' AND sa.sale_date BETWEEN ? AND ?
                GROUP BY sa.store_id, sh.time_slot, time_code.code_name, time_code.sort_order
                ORDER BY sa.store_id, time_code.sort_order
                """, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : storeHourlyRows) {
            long storeId = ((Number) row.get("store_id")).longValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("timeSlotCode", row.get("time_slot"));
            item.put("timeSlot", row.get("time_slot_name"));
            item.put("sales", asDecimal(row.get("total_sales")));
            hourlyByStore.computeIfAbsent(storeId, ignored -> new ArrayList<>()).add(item);
        }

        Map<Long, ComparisonTotals> currentComparable = comparisonDays > 0
                ? loadComparisonTotals(from, comparisonTo) : Map.of();
        Map<Long, ComparisonTotals> previousComparable = comparisonDays > 0
                ? loadComparisonTotals(previousFrom, previousTo) : Map.of();

        Map<LocalDate, DailyTotals> allDaily = new LinkedHashMap<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            allDaily.put(date, new DailyTotals(BigDecimal.ZERO, 0));
        }

        List<Map<String, Object>> stores = new ArrayList<>();
        for (StoreTotals store : totalsByStore.values()) {
            Map<LocalDate, DailyTotals> source = dailyByStore.getOrDefault(store.id(), Map.of());
            List<Map<String, Object>> storeDaily = new ArrayList<>();
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                DailyTotals daily = source.getOrDefault(date, new DailyTotals(BigDecimal.ZERO, 0));
                add(allDaily, date, daily);
                storeDaily.add(dailyRow(date, daily));
            }

            ComparisonTotals current = currentComparable.getOrDefault(
                    store.id(), new ComparisonTotals(BigDecimal.ZERO, 0));
            ComparisonTotals previous = previousComparable.getOrDefault(
                    store.id(), new ComparisonTotals(BigDecimal.ZERO, 0));
            String changeRateReason = null;
            BigDecimal changeRate = null;
            if (comparisonDays == 0) {
                changeRateReason = "IN_PROGRESS";
            } else if (current.recordedDays() < comparisonDays || previous.recordedDays() < comparisonDays) {
                changeRateReason = "INSUFFICIENT_HISTORY";
            } else if (previous.sales().signum() == 0) {
                changeRateReason = "NO_PREVIOUS_SALES";
            } else {
                changeRate = percentChange(current.sales(), previous.sales());
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(store.id()));
            item.put("name", store.name());
            item.put("region", store.region());
            item.put("areaType", store.areaType());
            item.put("totalSales", store.totalSales());
            item.put("orderCount", store.orderCount());
            item.put("averageDailySales", store.totalSales().divide(BigDecimal.valueOf(dayCount), 2, RoundingMode.HALF_UP));
            item.put("changeRate", changeRate);
            item.put("changeRateReason", changeRateReason);
            item.put("daily", storeDaily);
            item.put("hourly", hourlyByStore.getOrDefault(store.id(), List.of()));
            stores.add(item);
        }

        List<Map<String, Object>> daily = new ArrayList<>();
        for (Map.Entry<LocalDate, DailyTotals> entry : allDaily.entrySet()) {
            daily.add(dailyRow(entry.getKey(), entry.getValue()));
        }

        List<Map<String, Object>> hourly = jdbc.query("""
                SELECT sh.time_slot, time_code.code_name AS time_slot_name,
                       time_code.sort_order, SUM(sh.sales_amount) AS total_sales
                FROM SALES_HOURLY sh
                JOIN SALES sa ON sa.sale_id = sh.sale_id
                JOIN STORES s ON s.store_id = sa.store_id
                JOIN COMMON_CODES time_code
                  ON time_code.group_code = 'TIME_SLOT'
                 AND time_code.code = sh.time_slot
                 AND time_code.is_active = 1
                WHERE s.status <> 'DELETED' AND sa.sale_date BETWEEN ? AND ?
                GROUP BY sh.time_slot, time_code.code_name, time_code.sort_order
                ORDER BY time_code.sort_order
                """, (rs, rowNum) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            String timeSlotCode = rs.getString("time_slot");
            item.put("timeSlotCode", timeSlotCode);
            item.put("timeSlot", rs.getString("time_slot_name"));
            item.put("sales", asDecimal(rs.getObject("total_sales")));
            return item;
        }, Date.valueOf(from), Date.valueOf(to));

        List<Map<String, Object>> liveTrend = jdbc.query("""
                SELECT o.store_id, s.store_name,
                       DATE_FORMAT(o.ordered_at, '%H:%i:%s') AS order_minute,
                       SUM(o.total_amount) AS total_sales,
                       COUNT(*) AS order_count
                FROM SALES_ORDERS o
                JOIN STORES s ON s.store_id = o.store_id
                WHERE s.status <> 'DELETED' AND DATE(o.ordered_at) = ?
                GROUP BY o.store_id, s.store_name, DATE_FORMAT(o.ordered_at, '%H:%i:%s')
                ORDER BY order_minute, o.store_id
                """, (rs, rowNum) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("storeId", String.valueOf(rs.getLong("store_id")));
            item.put("storeName", rs.getString("store_name"));
            item.put("time", rs.getString("order_minute"));
            item.put("sales", asDecimal(rs.getObject("total_sales")));
            item.put("orderCount", rs.getLong("order_count"));
            return item;
        }, Date.valueOf(to));

        BigDecimal totalSales = totalsByStore.values().stream().map(StoreTotals::totalSales)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long orderCount = totalsByStore.values().stream().mapToLong(StoreTotals::orderCount).sum();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("totalSales", totalSales);
        result.put("orderCount", orderCount);
        result.put("averageOrderValue", orderCount == 0 ? BigDecimal.ZERO : totalSales.divide(BigDecimal.valueOf(orderCount), 2, RoundingMode.HALF_UP));
        result.put("stores", stores);
        result.put("daily", daily);
        result.put("hourly", hourly);
        result.put("liveTrendDate", to.toString());
        result.put("liveTrend", liveTrend);
        return result;
    }

    public List<Map<String, Object>> findBenchmarks(int year) {
        return jdbc.query("""
                SELECT s.store_id, s.store_name, area_code.code_name AS area_type, a.area_name,
                       b.industry_name, b.base_year, b.average_quarterly_sales
                FROM COMMERCIAL_AREA_SALES_AVERAGES b
                JOIN COMMERCIAL_AREAS a ON a.area_id = b.area_id
                JOIN STORES s ON s.area_id = a.area_id AND s.status <> 'DELETED'
                JOIN COMMON_CODES area_code
                  ON area_code.group_code = 'AREA_TYPE'
                 AND area_code.code = s.area_type
                 AND area_code.is_active = 1
                WHERE b.base_year = ? AND b.industry_name = '커피-음료'
                ORDER BY s.store_id
                """, (rs, rowNum) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("storeId", String.valueOf(rs.getLong("store_id")));
            item.put("name", rs.getString("store_name"));
            item.put("areaType", rs.getString("area_type"));
            item.put("areaName", rs.getString("area_name"));
            item.put("industry", rs.getString("industry_name"));
            item.put("year", rs.getInt("base_year"));
            item.put("average", asDecimal(rs.getObject("average_quarterly_sales")));
            return item;
        }, year);
    }

    private Map<Long, ComparisonTotals> loadComparisonTotals(LocalDate from, LocalDate to) {
        Map<Long, ComparisonTotals> totals = new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT sa.store_id, COALESCE(SUM(sa.total_sales), 0) AS total_sales,
                       COUNT(DISTINCT sa.sale_date) AS recorded_days
                FROM SALES sa
                JOIN STORES s ON s.store_id = sa.store_id
                WHERE s.status <> 'DELETED' AND sa.sale_date BETWEEN ? AND ?
                GROUP BY sa.store_id
                """, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : rows) {
            long storeId = ((Number) row.get("store_id")).longValue();
            totals.put(storeId, new ComparisonTotals(
                    asDecimal(row.get("total_sales")), ((Number) row.get("recorded_days")).longValue()));
        }
        return totals;
    }

    private static void add(Map<LocalDate, DailyTotals> totals, LocalDate date, DailyTotals value) {
        DailyTotals current = totals.get(date);
        totals.put(date, new DailyTotals(current.sales().add(value.sales()), current.orders() + value.orders()));
    }

    private static Map<String, Object> dailyRow(LocalDate date, DailyTotals daily) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("date", date.toString());
        item.put("sales", daily.sales());
        item.put("orderCount", daily.orders());
        return item;
    }

    private static BigDecimal percentChange(BigDecimal current, BigDecimal previous) {
        if (previous.compareTo(BigDecimal.ZERO) == 0) return null;
        return current.subtract(previous).multiply(BigDecimal.valueOf(100))
                .divide(previous, 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal asDecimal(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return BigDecimal.valueOf(number.doubleValue());
        return BigDecimal.ZERO;
    }

    private record StoreTotals(long id, String name, String region, String areaType,
                               BigDecimal totalSales, long orderCount) {}
    private record ComparisonTotals(BigDecimal sales, long recordedDays) {}
    private record DailyTotals(BigDecimal sales, long orders) {}
}
