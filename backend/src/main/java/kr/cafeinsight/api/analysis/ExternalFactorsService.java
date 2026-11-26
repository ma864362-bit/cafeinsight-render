package kr.cafeinsight.api.analysis;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import kr.cafeinsight.api.integration.IntegrationService;
import kr.cafeinsight.api.sales.SalesService;
import kr.cafeinsight.api.store.StoreDto;
import kr.cafeinsight.api.store.StoreService;
import kr.cafeinsight.api.weather.WeatherService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** MVC Model: combines real KMA forecast, Bank of Korea indicators, and store context. */
@Service
public class ExternalFactorsService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter SLOT_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Duration WEATHER_CACHE_TTL = Duration.ofMinutes(15);
    private static final Duration ECONOMY_CACHE_TTL = Duration.ofHours(6);

    private final WeatherService weatherService;
    private final IntegrationService integrations;
    private final StoreService storesService;
    private final SalesService salesService;
    private final SalesForecastService forecasts;
    private final ExternalDataCache externalCache;
    private volatile Map<String, Object> cachedWeather;
    private volatile Instant weatherCachedAt = Instant.EPOCH;
    private volatile Map<String, Object> cachedEconomy;
    private volatile Instant economyCachedAt = Instant.EPOCH;

    public ExternalFactorsService(WeatherService weatherService, IntegrationService integrations,
                                  StoreService storesService, SalesService salesService, SalesForecastService forecasts,
                                  ExternalDataCache externalCache) {
        this.weatherService = weatherService;
        this.integrations = integrations;
        this.storesService = storesService;
        this.salesService = salesService;
        this.forecasts = forecasts;
        this.externalCache = externalCache;
    }

    public Map<String, Object> analyze(String storeId, boolean forceRefresh) {
        List<StoreDto> activeStores = storesService.findAll();
        List<StoreDto> selectedStores;
        if (storeId == null || storeId.isBlank() || "all".equalsIgnoreCase(storeId)) {
            selectedStores = activeStores;
        } else {
            selectedStores = activeStores.stream()
                    .filter(store -> store.id().equals(storeId))
                    .toList();
            if (selectedStores.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "매장을 찾을 수 없습니다.");
        }

        Map<String, Object> weather = currentWeather(forceRefresh);
        Map<String, Object> economy = currentEconomy(forceRefresh);
        Map<String, Object> todaySales = todaySales(storeId);
        List<Map<String, Object>> storeContexts = selectedStores.stream().map(store -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", store.id());
            item.put("name", store.name());
            item.put("region", store.region());
            item.put("areaType", store.areaType());
            return item;
        }).toList();

        List<Map<String, Object>> recommendations = buildRecommendations(weather, economy, todaySales);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", Boolean.TRUE.equals(weather.get("ok")) || Boolean.TRUE.equals(economy.get("ok")));
        result.put("generatedAt", LocalDateTime.now(SEOUL).atZone(SEOUL).toOffsetDateTime().toString());
        result.put("selectedStoreId", storeId == null || storeId.isBlank() ? "all" : storeId);
        result.put("stores", storeContexts);
        result.put("weather", weather);
        result.put("schemaVersion", 2);
        result.put("forecast", forecasts.forecast(storeId, weather));
        result.put("todaySales", todaySales);
        result.put("todayAnalysis", buildTodayAnalysis(weather, todaySales));
        result.put("economy", economy);
        result.put("recommendations", recommendations);
        result.put("notice", "날씨는 기상청 단기예보의 서울 대표 격자이며, 경제지표는 전국 단위입니다. 매출과 함께 참고하는 자료이며 원인·영향을 단정하지 않습니다.");
        return result;
    }

    private Map<String, Object> currentWeather(boolean forceRefresh) {
        String weatherKey = ExternalDataCache.weatherKey();
        if (!forceRefresh) {
            Map<String, Object> shared = externalCache.get(weatherKey);
            if (shared != null && Boolean.TRUE.equals(shared.get("ok"))) return shared;
        }
        if (!forceRefresh && cachedWeather != null && Boolean.TRUE.equals(cachedWeather.get("ok"))
                && weatherCachedAt.atZone(SEOUL).toLocalDate().equals(LocalDate.now(SEOUL))
                && Duration.between(weatherCachedAt, Instant.now()).compareTo(WEATHER_CACHE_TTL) < 0) {
            return cachedWeather;
        }
        synchronized (this) {
            if (!forceRefresh) {
                Map<String, Object> shared = externalCache.get(weatherKey);
                if (shared != null && Boolean.TRUE.equals(shared.get("ok"))) return shared;
            }
            if (!forceRefresh && cachedWeather != null && Boolean.TRUE.equals(cachedWeather.get("ok"))
                    && weatherCachedAt.atZone(SEOUL).toLocalDate().equals(LocalDate.now(SEOUL))
                    && Duration.between(weatherCachedAt, Instant.now()).compareTo(WEATHER_CACHE_TTL) < 0) return cachedWeather;
            try {
                Map<String, Object> response = weatherService.testForecast(60, 127);
                Map<String, Object> normalized = normalizeWeather(response);
                normalized.put("fetchedAt", Instant.now().toString());
                cachedWeather = normalized;
                weatherCachedAt = Instant.now();
                externalCache.put(weatherKey, normalized, WEATHER_CACHE_TTL);
            } catch (RuntimeException exception) {
                cachedWeather = Map.of("ok", false, "provider", "기상청 단기예보", "message", safeMessage(exception));
                weatherCachedAt = Instant.now();
            }
            return cachedWeather;
        }
    }

    private Map<String, Object> currentEconomy(boolean forceRefresh) {
        if (!forceRefresh) {
            Map<String, Object> shared = externalCache.get(ExternalDataCache.ECONOMY_KEY);
            if (shared != null && Boolean.TRUE.equals(shared.get("ok"))) return shared;
        }
        if (!forceRefresh && cachedEconomy != null && Boolean.TRUE.equals(cachedEconomy.get("ok"))
                && Duration.between(economyCachedAt, Instant.now()).compareTo(ECONOMY_CACHE_TTL) < 0) return cachedEconomy;
        synchronized (this) {
            if (!forceRefresh) {
                Map<String, Object> shared = externalCache.get(ExternalDataCache.ECONOMY_KEY);
                if (shared != null && Boolean.TRUE.equals(shared.get("ok"))) return shared;
            }
            if (!forceRefresh && cachedEconomy != null && Boolean.TRUE.equals(cachedEconomy.get("ok"))
                    && Duration.between(economyCachedAt, Instant.now()).compareTo(ECONOMY_CACHE_TTL) < 0) return cachedEconomy;
            Map<String, Object> response = integrations.recentCafeEconomyIndicators();
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("ok", Boolean.TRUE.equals(response.get("ok")));
            normalized.put("provider", "한국은행 경제통계시스템(ECOS)");
            normalized.put("indicators", response.getOrDefault("indicators", List.of()));
            normalized.put("count", response.getOrDefault("count", 0));
            normalized.put("targetMonth", response.getOrDefault("targetMonth", ""));
            normalized.put("previousMonth", response.getOrDefault("previousMonth", ""));
            normalized.put("fetchedAt", Instant.now().toString());
            if (!Boolean.TRUE.equals(response.get("ok"))) normalized.put("message",
                    response.getOrDefault("message", "한국은행 경제지표를 불러오지 못했습니다."));
            cachedEconomy = normalized;
            economyCachedAt = Instant.now();
            externalCache.put(ExternalDataCache.ECONOMY_KEY, normalized, ECONOMY_CACHE_TTL);
            return cachedEconomy;
        }
    }

    private Map<String, Object> todaySales(String storeId) {
        try {
            LocalDate today = LocalDate.now(SEOUL);
            LocalTime cutoff = LocalTime.now(SEOUL).withSecond(0).withNano(0);
            List<Map<String, Object>> rows = salesService.findOrderTotalsByDate(today, today, cutoff, storeId);
            Map<String, Object> row = rows.isEmpty() ? Map.of() : rows.get(0);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("date", today.toString());
            result.put("throughTime", cutoff.toString());
            result.put("sales", row.getOrDefault("sales", 0));
            result.put("orderCount", row.getOrDefault("orderCount", 0));
            return result;
        } catch (RuntimeException exception) {
            String message = exception instanceof ResponseStatusException status && status.getReason() != null
                    ? status.getReason() : "오늘 주문 매출을 조회하지 못했습니다.";
            return Map.of("ok", false, "message", message);
        }
    }

    private static Double asDouble(Object value) {
        if (value == null) return null;
        try { return Double.valueOf(String.valueOf(value)); }
        catch (RuntimeException ignored) { return null; }
    }

    private Map<String, Object> normalizeWeather(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean ok = Boolean.TRUE.equals(source.get("ok"));
        result.put("ok", ok);
        result.put("provider", source.getOrDefault("provider", "기상청 단기예보"));
        result.put("baseDate", source.getOrDefault("baseDate", ""));
        result.put("baseTime", source.getOrDefault("baseTime", ""));
        result.put("grid", Map.of("nx", source.getOrDefault("nx", 60), "ny", source.getOrDefault("ny", 127), "label", "서울 대표 격자"));
        if (!ok) {
            result.put("message", source.getOrDefault("resultMessage", "기상청 예보를 가져오지 못했습니다."));
            result.put("forecasts", List.of());
            return result;
        }

        Object raw = source.get("response");
        if (!(raw instanceof JsonNode json)) {
            result.put("ok", false);
            result.put("message", "기상청 응답 형식을 확인할 수 없습니다.");
            result.put("forecasts", List.of());
            return result;
        }

        JsonNode rows = json.path("response").path("body").path("items").path("item");
        Map<String, Map<String, String>> slots = new java.util.TreeMap<>();
        if (rows.isArray()) {
            for (JsonNode row : rows) {
                String date = row.path("fcstDate").asText("");
                String time = row.path("fcstTime").asText("");
                String category = row.path("category").asText("");
                if (date.isBlank() || time.isBlank() || category.isBlank()) continue;
                slots.computeIfAbsent(date + time, ignored -> new LinkedHashMap<>()).put(category, row.path("fcstValue").asText(""));
            }
        }

        String nowKey = LocalDateTime.now(SEOUL).format(SLOT_FORMAT);
        String todayKey = LocalDate.now(SEOUL).format(DATE_FORMAT);
        List<Map<String, Object>> allForecasts = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> slot : slots.entrySet()) {
            Map<String, String> values = slot.getValue();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", slot.getKey().substring(0, 8));
            point.put("time", slot.getKey().substring(8));
            point.put("temperatureC", values.getOrDefault("TMP", ""));
            point.put("rainProbability", values.getOrDefault("POP", ""));
            point.put("precipitationMm", values.getOrDefault("PCP", "강수없음"));
            point.put("precipitationType", precipitationType(values.getOrDefault("PTY", "0")));
            point.put("sky", sky(values.getOrDefault("SKY", "")));
            point.put("humidity", values.getOrDefault("REH", ""));
            point.put("windSpeed", values.getOrDefault("WSD", ""));
            allForecasts.add(point);
        }

        List<Map<String, Object>> todayForecasts = allForecasts.stream()
                .filter(point -> todayKey.equals(point.get("date"))).toList();
        if (!todayForecasts.isEmpty()) {
            List<Double> temperatures = todayForecasts.stream().map(point -> asDouble(point.get("temperatureC")))
                    .filter(java.util.Objects::nonNull).toList();
            int maxRainProbability = todayForecasts.stream().mapToInt(point -> parseInt(point.get("rainProbability"))).max().orElse(0);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("date", LocalDate.now(SEOUL).toString());
            summary.put("forecastCount", todayForecasts.size());
            summary.put("minTemperatureC", temperatures.isEmpty() ? null : temperatures.stream().mapToDouble(Double::doubleValue).min().orElse(0));
            summary.put("maxTemperatureC", temperatures.isEmpty() ? null : temperatures.stream().mapToDouble(Double::doubleValue).max().orElse(0));
            summary.put("averageTemperatureC", temperatures.isEmpty() ? null : temperatures.stream().mapToDouble(Double::doubleValue).average().orElse(0));
            summary.put("maxRainProbability", maxRainProbability);
            summary.put("condition", maxRainProbability >= 50 ? "비 가능성 있음" : todayForecasts.get(0).get("sky"));
            result.put("todaySummary", summary);
            result.put("todayForecasts", todayForecasts);
        } else {
            result.put("todaySummary", Map.of("date", LocalDate.now(SEOUL).toString(), "forecastCount", 0,
                    "message", "오늘 예보 자료가 응답에 없습니다."));
            result.put("todayForecasts", List.of());
        }

        List<Map<String, Object>> forecasts = allForecasts.stream()
                .filter(point -> (String.valueOf(point.get("date")) + String.valueOf(point.get("time"))).compareTo(nowKey) >= 0)
                .limit(8).toList();
        result.put("forecasts", forecasts);
        if (!forecasts.isEmpty()) {
            Map<String, Object> first = forecasts.get(0);
            result.put("summary", first.get("temperatureC") + "°C · " + first.get("sky") + " · 강수확률 " + first.get("rainProbability") + "%");
        } else {
            result.put("summary", "표시할 향후 예보가 없습니다.");
        }
        return result;
    }

    private String buildTodayAnalysis(Map<String, Object> weather, Map<String, Object> todaySales) {
        String salesText = Boolean.TRUE.equals(todaySales.get("ok"))
                ? "현재 시각 " + todaySales.getOrDefault("throughTime", "") + "까지 주문 "
                    + todaySales.getOrDefault("orderCount", 0) + "건, 매출 "
                    + String.format(java.util.Locale.KOREA, "%,.0f원", valueOrZero(todaySales.get("sales"))) + "입니다. "
                : "오늘 DB 주문 자료를 확인하지 못했습니다. ";
        @SuppressWarnings("unchecked")
        Map<String, Object> day = (Map<String, Object>) weather.getOrDefault("todaySummary", Map.of());
        if (!Boolean.TRUE.equals(weather.get("ok")) || parseInt(day.get("forecastCount")) == 0) {
            return salesText + "오늘 날씨 예보를 확인할 수 없어 날씨를 반영한 분석은 보류합니다.";
        }
        String weatherText = "오늘 서울 예보는 평균기온 " + formatNumber(day.get("averageTemperatureC")) + "°C, 최고 강수확률 "
                + day.getOrDefault("maxRainProbability", 0) + "%입니다. ";
        return salesText + weatherText + "매출은 현재까지 누계이며, 예보는 수요의 원인으로 단정하지 않고 운영 준비에 참고하세요.";
    }

    private List<Map<String, Object>> buildRecommendations(Map<String, Object> weather,
                                                            Map<String, Object> economy,
                                                            Map<String, Object> todaySales) {
        List<Map<String, Object>> recommendations = new ArrayList<>();
        @SuppressWarnings("unchecked")
        Map<String, Object> day = (Map<String, Object>) weather.getOrDefault("todaySummary", Map.of());
        if (Boolean.TRUE.equals(weather.get("ok")) && parseInt(day.get("forecastCount")) > 0) {
            int rain = parseInt(day.get("maxRainProbability"));
            Double temperature = asDouble(day.get("averageTemperatureC"));
            if (rain >= 50) addRecommendation(recommendations, "날씨", "우천 대비",
                    "비 예보 시간대에 테이크아웃 컵과 포장재를 점검하고, 매장 입구 동선을 정리하세요.",
                    "오늘 강수확률 최고 " + rain + "% 예보");
            if (temperature != null && temperature <= 5) addRecommendation(recommendations, "날씨", "따뜻한 음료 준비",
                    "추운 시간대에 잘 팔리는 따뜻한 메뉴의 재료와 컵 재고를 확인하세요.",
                    "오늘 평균기온 예보 " + formatNumber(temperature) + "°C");
            else if (temperature != null && temperature >= 28) addRecommendation(recommendations, "날씨", "차가운 음료 준비",
                    "더운 시간대에 대비해 얼음과 차가운 음료 재료를 점검하세요.",
                    "오늘 평균기온 예보 " + formatNumber(temperature) + "°C");
            if (recommendations.stream().noneMatch(item -> "날씨".equals(item.get("category")))) {
                addRecommendation(recommendations, "날씨", "시간대별 준비",
                        "오늘 시간대별 예보에 맞춰 인기 메뉴 재고를 준비하고, 매출·주문 흐름을 영업 중 확인하세요.",
                        "서울 대표 격자 오늘 단기예보");
            }
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> indicators = (List<Map<String, Object>>) economy.getOrDefault("indicators", List.of());
        for (Map<String, Object> indicator : indicators) {
            if (indicator.get("currentValue") == null) continue;
            String name = String.valueOf(indicator.get("name"));
            Double change = asDouble(indicator.get("change"));
            String period = String.valueOf(indicator.getOrDefault("period", "최근 발표치"));
            if (name.contains("CCSI")) {
                Double value = asDouble(indicator.get("currentValue"));
                if (value != null && (value < 100 || (change != null && change < 0))) {
                    addRecommendation(recommendations, "소비심리", "부담 낮은 선택지 유지",
                            "소비심리가 약하거나 낮아진 흐름이면 가격대가 다양한 메뉴와 간단한 세트 선택지를 유지하고, 재료 폐기를 줄이도록 소량 준비하세요.",
                            period + " CCSI " + indicator.get("currentValue") + (change == null ? "" : " (직전 자료 대비 " + change + "p)"));
                } else {
                    addRecommendation(recommendations, "소비심리", "세트 메뉴 소규모 점검",
                            "소비심리가 기준선보다 높거나 개선된 흐름이면 커피와 디저트 세트를 제한된 기간 시험하고 주문 수와 객단가를 확인하세요.",
                            period + " CCSI " + indicator.get("currentValue") + (change == null ? "" : " (직전 자료 대비 " + change + "p)"));
                }
            } else if (name.contains("커피")) {
                addRecommendation(recommendations, "커피 물가", "가격·원가 함께 점검",
                        change != null && change > 0
                                ? "커피(외식) 가격지수가 올랐더라도 우리 매장의 매입 원가를 뜻하지 않습니다. 원두·우유 매입가와 메뉴별 마진을 따로 확인한 뒤 가격을 조정하세요."
                                : "전국 커피(외식) 가격지수는 참고자료입니다. 실제 매입 단가와 메뉴별 마진을 기준으로 가격을 유지할지 판단하세요.",
                        period + " 커피(외식) 지수 " + indicator.get("currentValue") + (change == null ? "" : " (직전 자료 대비 " + change + "p)"));
            } else if (name.contains("민간소비")) {
                addRecommendation(recommendations, "민간소비", "발주량 탄력 운영",
                        change != null && change > 0
                                ? "민간소비 지표가 개선된 흐름이면 인기 메뉴 재고를 유지하되, 매장 주문 증가가 확인되는 품목부터 발주량을 조정하세요."
                                : "민간소비 지표가 약하거나 변화가 크지 않다면 유통기한이 짧은 재료는 소량으로 나눠 준비하고, 실제 매장 주문을 기준으로 발주하세요.",
                        period + " 민간소비 " + indicator.get("currentValue") + (change == null ? "" : " (직전 자료 대비 " + change + indicator.getOrDefault("unit", "") + ")"));
            }
        }
        if (Boolean.TRUE.equals(todaySales.get("ok")) && asDouble(todaySales.get("orderCount")) != null
                && asDouble(todaySales.get("orderCount")) == 0) {
            addRecommendation(recommendations, "매출", "주문 기록 확인",
                    "현재 시각까지 저장된 주문이 없어요. 영업 시작 전이라면 이후 주문 흐름을 확인하고, 영업 중이라면 주문 저장 연결 상태를 점검하세요.",
                    "오늘 " + todaySales.getOrDefault("throughTime", "") + " 기준");
        }
        return recommendations;
    }

    private static void addRecommendation(List<Map<String, Object>> list, String category,
                                          String title, String detail, String basis) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("category", category);
        item.put("title", title);
        item.put("detail", detail);
        item.put("basis", basis);
        list.add(item);
    }

    private static String formatNumber(Object value) {
        Double number = asDouble(value);
        return number == null ? "자료 없음" : String.format(java.util.Locale.KOREA, "%.1f", number);
    }

    private static double valueOrZero(Object value) {
        Double number = asDouble(value);
        return number == null ? 0.0 : number;
    }

    private static String precipitationType(String code) {
        return switch (code) {
            case "1" -> "비";
            case "2" -> "비/눈";
            case "3" -> "눈";
            case "4" -> "소나기";
            case "5" -> "빗방울";
            case "6" -> "빗방울/눈날림";
            case "7" -> "눈날림";
            default -> "없음";
        };
    }

    private static String sky(String code) {
        return switch (code) {
            case "1" -> "맑음";
            case "3" -> "구름 많음";
            case "4" -> "흐림";
            default -> "정보 없음";
        };
    }

    private static int parseInt(Object value) {
        try { return Integer.parseInt(String.valueOf(value)); }
        catch (RuntimeException ignored) { return 0; }
    }

    private static String safeMessage(RuntimeException exception) {
        if (exception instanceof ResponseStatusException status && status.getReason() != null) return status.getReason();
        return "기상청 예보를 가져오지 못했습니다. KMA_SERVICE_KEY와 서버 로그를 확인하세요.";
    }
}
