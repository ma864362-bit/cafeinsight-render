package kr.cafeinsight.api.analysis;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import kr.cafeinsight.api.integration.IntegrationService;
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
    private static final Duration WEATHER_CACHE_TTL = Duration.ofMinutes(15);
    private static final Duration ECONOMY_CACHE_TTL = Duration.ofHours(6);

    private final WeatherService weatherService;
    private final IntegrationService integrations;
    private final StoreService storesService;
    private volatile Map<String, Object> cachedWeather;
    private volatile Instant weatherCachedAt = Instant.EPOCH;
    private volatile Map<String, Object> cachedEconomy;
    private volatile Instant economyCachedAt = Instant.EPOCH;

    public ExternalFactorsService(WeatherService weatherService, IntegrationService integrations,
                                  StoreService storesService) {
        this.weatherService = weatherService;
        this.integrations = integrations;
        this.storesService = storesService;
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
        List<Map<String, Object>> storeContexts = selectedStores.stream().map(store -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", store.id());
            item.put("name", store.name());
            item.put("region", store.region());
            item.put("areaType", store.areaType());
            return item;
        }).toList();

        List<String> insights = buildInsights(weather, economy);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", Boolean.TRUE.equals(weather.get("ok")) || Boolean.TRUE.equals(economy.get("ok")));
        result.put("generatedAt", LocalDateTime.now(SEOUL).atZone(SEOUL).toOffsetDateTime().toString());
        result.put("selectedStoreId", storeId == null || storeId.isBlank() ? "all" : storeId);
        result.put("stores", storeContexts);
        result.put("weather", weather);
        result.put("economy", economy);
        result.put("insights", insights);
        result.put("notice", "날씨는 서울 대표 격자 예보이며, 경제지표는 전국 단위 지표입니다. 두 자료만으로 개별 매장의 매출 원인을 단정하지 않습니다.");
        return result;
    }

    private Map<String, Object> currentWeather(boolean forceRefresh) {
        if (!forceRefresh && cachedWeather != null && Duration.between(weatherCachedAt, Instant.now()).compareTo(WEATHER_CACHE_TTL) < 0) {
            return cachedWeather;
        }
        synchronized (this) {
            if (!forceRefresh && cachedWeather != null && Duration.between(weatherCachedAt, Instant.now()).compareTo(WEATHER_CACHE_TTL) < 0) return cachedWeather;
            try {
                Map<String, Object> response = weatherService.testForecast(60, 127);
                Map<String, Object> normalized = normalizeWeather(response);
                normalized.put("fetchedAt", Instant.now().toString());
                cachedWeather = normalized;
                weatherCachedAt = Instant.now();
            } catch (RuntimeException exception) {
                cachedWeather = Map.of("ok", false, "provider", "기상청 단기예보", "message", safeMessage(exception));
                weatherCachedAt = Instant.now();
            }
            return cachedWeather;
        }
    }

    private Map<String, Object> currentEconomy(boolean forceRefresh) {
        if (!forceRefresh && cachedEconomy != null && Duration.between(economyCachedAt, Instant.now()).compareTo(ECONOMY_CACHE_TTL) < 0) return cachedEconomy;
        synchronized (this) {
            if (!forceRefresh && cachedEconomy != null && Duration.between(economyCachedAt, Instant.now()).compareTo(ECONOMY_CACHE_TTL) < 0) return cachedEconomy;
            Map<String, Object> response = integrations.testEcos();
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("ok", Boolean.TRUE.equals(response.get("ok")));
            normalized.put("provider", "한국은행 경제통계시스템(ECOS)");
            normalized.put("indicators", response.getOrDefault("indicators", List.of()));
            normalized.put("count", response.getOrDefault("count", 0));
            normalized.put("fetchedAt", Instant.now().toString());
            if (!Boolean.TRUE.equals(response.get("ok"))) normalized.put("message", response.getOrDefault("message", "경제지표를 불러오지 못했습니다."));
            cachedEconomy = normalized;
            economyCachedAt = Instant.now();
            return cachedEconomy;
        }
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
        List<Map<String, Object>> forecasts = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> slot : slots.entrySet()) {
            if (slot.getKey().compareTo(nowKey) < 0) continue;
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
            forecasts.add(point);
            if (forecasts.size() == 8) break;
        }

        result.put("forecasts", forecasts);
        if (!forecasts.isEmpty()) {
            Map<String, Object> first = forecasts.get(0);
            result.put("summary", first.get("temperatureC") + "°C · " + first.get("sky") + " · 강수확률 " + first.get("rainProbability") + "%");
        } else {
            result.put("summary", "표시할 향후 예보가 없습니다.");
        }
        return result;
    }

    private List<String> buildInsights(Map<String, Object> weather, Map<String, Object> economy) {
        List<String> insights = new ArrayList<>();
        if (Boolean.TRUE.equals(weather.get("ok"))) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> forecasts = (List<Map<String, Object>>) weather.getOrDefault("forecasts", List.of());
            if (!forecasts.isEmpty()) {
                Map<String, Object> first = forecasts.get(0);
                int rain = parseInt(first.get("rainProbability"));
                int temperature = parseInt(first.get("temperatureC"));
                if (rain >= 60 || !"없음".equals(first.get("precipitationType"))) {
                    insights.add("가까운 예보 시간에 비·눈 가능성이 있습니다. 픽업 동선과 포장 준비를 점검하고, 이후 시간대 매출과 함께 확인하세요.");
                } else if (temperature <= 5) {
                    insights.add("낮은 기온이 예보됩니다. 따뜻한 음료 준비를 검토하고, 실제 메뉴 주문 변화는 매출 화면에서 확인하세요.");
                } else if (temperature >= 28) {
                    insights.add("높은 기온이 예보됩니다. 차가운 음료 재고를 점검하고, 날씨가 매출 변화를 일으켰다고 단정하지 말고 주문 흐름과 비교하세요.");
                } else {
                    insights.add("현재 예보에서 강한 강수 신호는 확인되지 않습니다. 예보 시간대와 매출 추이를 나란히 살펴보세요.");
                }
            }
        }
        if (Boolean.TRUE.equals(economy.get("ok"))) {
            insights.add("한국은행 지표는 전국 단위의 경제 흐름 참고자료입니다. 지표의 발표 주기와 매장 매출 기간이 다르므로 직접적인 원인·영향으로 해석하지 않습니다.");
        }
        if (insights.isEmpty()) insights.add("연동 키와 서버 연결을 확인하면 분석 자료가 표시됩니다.");
        return insights;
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
