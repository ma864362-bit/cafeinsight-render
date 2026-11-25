package kr.cafeinsight.api.weather;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class WeatherService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final int[] BASE_HOURS = {2, 5, 8, 11, 14, 17, 20, 23};
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    private final ObjectMapper mapper;
    private final RestClient restClient = RestClient.create();
    private final String serviceKey;
    private final String baseUrl;

    public WeatherService(ObjectMapper mapper,
                          @Value("${app.weather.service-key:}") String serviceKey,
                          @Value("${app.weather.base-url}") String baseUrl) {
        this.mapper = mapper;
        this.serviceKey = serviceKey.trim();
        this.baseUrl = baseUrl;
    }

    public Map<String, Object> testForecast(int nx, int ny) {
        if (serviceKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "KMA_SERVICE_KEY가 설정되지 않았습니다. backend/.env에 인증키를 입력하세요.");
        }
        if (nx < 1 || nx > 149 || ny < 1 || ny > 253) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "nx는 1~149, ny는 1~253 범위여야 합니다.");
        }

        ForecastBase forecastBase = latestPublishedBase(LocalDateTime.now(SEOUL));
        URI uri = UriComponentsBuilder.fromUriString(baseUrl)
                .queryParam("serviceKey", serviceKey)
                .queryParam("pageNo", 1)
                .queryParam("numOfRows", 1000)
                .queryParam("dataType", "JSON")
                .queryParam("base_date", forecastBase.date().format(DATE_FORMAT))
                .queryParam("base_time", String.format("%02d00", forecastBase.hour()))
                .queryParam("nx", nx)
                .queryParam("ny", ny)
                .build()
                .encode(StandardCharsets.UTF_8)
                .toUri();

        String rawResponse;
        try {
            rawResponse = restClient.get().uri(uri).retrieve().body(String.class);
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "기상청 API 호출에 실패했습니다. 인증키 승인 상태와 인터넷 연결을 확인하세요.");
        }

        Object providerResponse = rawResponse;
        boolean successful = false;
        String providerResultCode = "";
        String providerResultMessage = "";
        try {
            JsonNode json = mapper.readTree(rawResponse);
            providerResponse = json;
            JsonNode header = json.path("response").path("header");
            providerResultCode = header.path("resultCode").asText("");
            providerResultMessage = header.path("resultMsg").asText("");
            successful = "00".equals(providerResultCode);
        } catch (Exception ignored) {
            // 인증 오류가 XML이나 일반 문자열로 오면 원문을 테스트 결과에 담습니다.
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", successful);
        result.put("provider", "기상청_단기예보 조회서비스");
        result.put("endpoint", "getVilageFcst");
        result.put("resultCode", providerResultCode);
        result.put("resultMessage", providerResultMessage);
        result.put("baseDate", forecastBase.date().format(DATE_FORMAT));
        result.put("baseTime", String.format("%02d00", forecastBase.hour()));
        result.put("nx", nx);
        result.put("ny", ny);
        result.put("response", providerResponse);
        return result;
    }

    private static ForecastBase latestPublishedBase(LocalDateTime now) {
        // 발표 직후 자료 등록 시간을 고려해 15분 전을 기준으로 가장 가까운 발표시각을 고릅니다.
        LocalDateTime availableAt = now.minusMinutes(15);
        for (int index = BASE_HOURS.length - 1; index >= 0; index--) {
            if (availableAt.getHour() >= BASE_HOURS[index]) {
                return new ForecastBase(availableAt.toLocalDate(), BASE_HOURS[index]);
            }
        }
        return new ForecastBase(availableAt.toLocalDate().minusDays(1), 23);
    }

    private record ForecastBase(LocalDate date, int hour) {}
}
