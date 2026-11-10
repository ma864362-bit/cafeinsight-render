package kr.cafeinsight.api.sales;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.demo-sales.enabled", havingValue = "true", matchIfMissing = true)
public class DemoSalesHistorySeeder {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ResourceLoader resourceLoader;

    public DemoSalesHistorySeeder(JdbcTemplate jdbc, ObjectMapper mapper, ResourceLoader resourceLoader) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.resourceLoader = resourceLoader;
    }

    // 2025년 상권 분기 평균은 매장 간 규모 차이만 참고하고,
    // 실제 시연 매출은 카페 한 매장의 현실적인 범위로 축소합니다.
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedRecentHistory() {
        Map<String, DailyProfile> profiles = loadDailyProfiles();
        List<StoreReference> stores = jdbc.query("""
                SELECT s.store_id, s.store_name, b.average_quarterly_sales
                FROM STORES s
                JOIN COMMERCIAL_AREA_SALES_AVERAGES b ON b.area_id = s.area_id
                WHERE s.status <> 'DELETED'
                  AND b.base_year = 2025
                  AND b.industry_name = '커피-음료'
                ORDER BY s.store_id
                """, (rs, rowNum) -> new StoreReference(
                rs.getLong("store_id"), rs.getString("store_name"),
                rs.getBigDecimal("average_quarterly_sales")));
        if (stores.isEmpty()) return;

        double minimumReference = stores.stream()
                .map(StoreReference::quarterlyAverage)
                .filter(value -> value.signum() > 0)
                .mapToDouble(BigDecimal::doubleValue)
                .min().orElse(1.0);
        LocalDate today = LocalDate.now(SEOUL);

        for (StoreReference store : stores) {
            DailyProfile profile = profiles.get(store.name());
            if (profile == null || profile.orderCount() == 0 || profile.totalSales().signum() <= 0) continue;

            long previousBaseSales = adjustedDailySales(store.quarterlyAverage(), minimumReference);
            for (int daysAgo = 29; daysAgo >= 1; daysAgo--) {
                LocalDate saleDate = today.minusDays(daysAgo);
                double variation = 0.93
                        + Math.floorMod(store.id() * 31 + saleDate.getDayOfYear() * 17L, 15) / 100.0;
                long legacyExpectedSales = roundToThousand(
                        previousBaseSales * dayFactor(saleDate.getDayOfWeek()) * variation);
                int legacyExpectedCount = Math.max(1, (int) Math.round(legacyExpectedSales / 13_000.0));
                long totalSales = roundToThousand(profile.totalSales().doubleValue()
                        * dayFactor(saleDate.getDayOfWeek()) * variation);

                List<HistoryRow> existing = jdbc.query("""
                        SELECT sale_id, total_sales, order_count FROM SALES
                        WHERE store_id = ? AND sale_date = ?
                        """, (rs, rowNum) -> new HistoryRow(rs.getLong("sale_id"),
                        rs.getBigDecimal("total_sales"), rs.getInt("order_count")),
                        store.id(), Date.valueOf(saleDate));

                long saleId;
                if (existing.isEmpty()) {
                    jdbc.update("""
                            INSERT INTO SALES (store_id, sale_date, total_sales, order_count)
                            VALUES (?, ?, ?, ?)
                            """, store.id(), Date.valueOf(saleDate), BigDecimal.valueOf(totalSales), profile.orderCount());
                    Long insertedId = jdbc.queryForObject("""
                            SELECT sale_id FROM SALES WHERE store_id = ? AND sale_date = ?
                            """, Long.class, store.id(), Date.valueOf(saleDate));
                    if (insertedId == null) throw new IllegalStateException("시연 매출의 날짜별 합계를 저장하지 못했습니다.");
                    saleId = insertedId;
                } else {
                    HistoryRow row = existing.get(0);
                    if (!isPreviousSeederRow(row, legacyExpectedSales, legacyExpectedCount)
                            && !isEmptyHistoryRow(row, store.id(), saleDate)) continue;
                    saleId = row.saleId();
                    jdbc.update("""
                            UPDATE SALES SET total_sales = ?, order_count = ? WHERE sale_id = ?
                            """, BigDecimal.valueOf(totalSales), profile.orderCount(), saleId);
                    jdbc.update("DELETE FROM SALES_HOURLY WHERE sale_id = ?", saleId);
                }
                writeHourlySales(saleId, totalSales, profile);
            }
        }
    }

    private Map<String, DailyProfile> loadDailyProfiles() {
        Map<String, ProfileAccumulator> accumulators = new LinkedHashMap<>();
        try (InputStream input = resourceLoader.getResource("classpath:realtime_orders.json").getInputStream()) {
            JsonNode root = mapper.readTree(input);
            root.path("orders").forEach(order -> {
                String storeName = order.path("storeName").asText();
                BigDecimal amount = order.path("totalAmount").decimalValue();
                String slot = order.path("timeSlotCode").asText();
                ProfileAccumulator profile = accumulators.computeIfAbsent(storeName,
                        ignored -> new ProfileAccumulator());
                profile.totalSales = profile.totalSales.add(amount);
                profile.orderCount++;
                profile.slotSales.merge(slot, amount, BigDecimal::add);
            });
        } catch (Exception exception) {
            throw new IllegalStateException("일별 시연 주문 데이터를 읽지 못했습니다.", exception);
        }

        Map<String, DailyProfile> profiles = new LinkedHashMap<>();
        accumulators.forEach((name, profile) -> profiles.put(name,
                new DailyProfile(profile.totalSales, profile.orderCount, profile.slotSales)));
        return profiles;
    }

    private boolean isPreviousSeederRow(HistoryRow row, long expectedSales, int expectedCount) {
        if (row.totalSales().compareTo(BigDecimal.valueOf(expectedSales)) != 0
                || row.orderCount() != expectedCount) return false;
        BigDecimal hourlyTotal = jdbc.queryForObject("""
                SELECT COALESCE(SUM(sales_amount), 0) FROM SALES_HOURLY WHERE sale_id = ?
                """, BigDecimal.class, row.saleId());
        return hourlyTotal != null && hourlyTotal.compareTo(row.totalSales()) == 0;
    }

    private boolean isEmptyHistoryRow(HistoryRow row, long storeId, LocalDate saleDate) {
        if (row.orderCount() != 0 || row.totalSales().signum() != 0) return false;
        Integer orderDetails = jdbc.queryForObject("""
                SELECT COUNT(*) FROM SALES_ORDERS WHERE store_id = ? AND DATE(ordered_at) = ?
                """, Integer.class, storeId, Date.valueOf(saleDate));
        BigDecimal hourlyTotal = jdbc.queryForObject("""
                SELECT COALESCE(SUM(sales_amount), 0) FROM SALES_HOURLY WHERE sale_id = ?
                """, BigDecimal.class, row.saleId());
        return (orderDetails == null || orderDetails == 0)
                && (hourlyTotal == null || hourlyTotal.signum() == 0);
    }

    private void writeHourlySales(long saleId, long totalSales, DailyProfile profile) {
        BigDecimal total = BigDecimal.valueOf(totalSales);
        BigDecimal remaining = total;
        List<Map.Entry<String, BigDecimal>> slots = new ArrayList<>(profile.slotSales().entrySet());
        for (int index = 0; index < slots.size(); index++) {
            Map.Entry<String, BigDecimal> slot = slots.get(index);
            BigDecimal amount = index == slots.size() - 1
                    ? remaining
                    : total.multiply(slot.getValue().divide(profile.totalSales(), 10, RoundingMode.HALF_UP))
                            .setScale(-3, RoundingMode.HALF_UP).setScale(2);
            remaining = remaining.subtract(amount);
            jdbc.update("""
                    INSERT INTO SALES_HOURLY (sale_id, time_slot, sales_amount)
                    VALUES (?, ?, ?)
                    """, saleId, slot.getKey(), amount);
        }
    }

    private static long adjustedDailySales(BigDecimal quarterlyAverage, double minimumReference) {
        double relative = Math.max(1.0, quarterlyAverage.doubleValue() / minimumReference);
        double referenceInfluence = Math.min(550_000.0, Math.log10(relative) * 230_000.0);
        return roundToThousand(1_100_000.0 + referenceInfluence);
    }

    private static double dayFactor(DayOfWeek day) {
        return switch (day) {
            case MONDAY -> 0.92;
            case TUESDAY -> 0.95;
            case WEDNESDAY -> 1.00;
            case THURSDAY -> 1.04;
            case FRIDAY -> 1.13;
            case SATURDAY -> 1.18;
            case SUNDAY -> 1.08;
        };
    }

    private static long roundToThousand(double amount) {
        return Math.round(amount / 1_000.0) * 1_000L;
    }

    private record StoreReference(long id, String name, BigDecimal quarterlyAverage) {}
    private record HistoryRow(long saleId, BigDecimal totalSales, int orderCount) {}
    private record DailyProfile(BigDecimal totalSales, int orderCount, Map<String, BigDecimal> slotSales) {}

    private static class ProfileAccumulator {
        private BigDecimal totalSales = BigDecimal.ZERO;
        private int orderCount;
        private final Map<String, BigDecimal> slotSales = new LinkedHashMap<>();
    }
}
