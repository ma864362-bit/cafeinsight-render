package kr.cafeinsight.api.integration;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;
import kr.cafeinsight.api.sales.SalesService;

@Service
public class IntegrationService {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Duration GROQ_CACHE_TIME = Duration.ofMinutes(2);
    private static final int GROQ_DAILY_TEST_LIMIT = 20;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String GROQ_PROMPT = "Cafe Insight API 연결 테스트입니다. 한국어로 'Groq 연결 성공'을 포함한 짧은 한 문장만 답하세요.";

    private final ObjectMapper mapper;
    private final SalesService salesService;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final String ecosKey;
    private final String groqKey;
    private final String groqModel;
    private Instant groqCachedAt;
    private Map<String, Object> groqCachedResult;
    private LocalDate groqUsageDate;
    private int groqTestsToday;

    public IntegrationService(ObjectMapper mapper, SalesService salesService,
            @Value("${app.ecos.api-key:}") String ecosKey,
            @Value("${app.groq.api-key:}") String groqKey,
            @Value("${app.groq.model:qwen/qwen3.8-27b}") String groqModel) {
        this.mapper = mapper;
        this.salesService = salesService;
        this.ecosKey = ecosKey.trim();
        this.groqKey = groqKey.trim();
        this.groqModel = groqModel.trim();
    }

    public Map<String, Object> status() {
        return Map.of(
                "ecosConfigured", !ecosKey.isBlank(),
                "groqConfigured", !groqKey.isBlank(),
                "groqModel", groqModel);
    }

    public Map<String, Object> testEcos() {
        if (ecosKey.isBlank()) {
            return failure("ECOS", "BOK_ECOS_API_KEY를 백엔드 설정에 입력하세요.");
        }
        try {
            URI uri = UriComponentsBuilder.fromUriString("https://ecos.bok.or.kr/api")
                    .pathSegment("KeyStatisticList", ecosKey, "json", "kr", "1", "10")
                    .build().encode().toUri();
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                return failure("ECOS", "한국은행 응답 코드 " + response.statusCode() + "입니다. 인증키와 서비스 상태를 확인하세요.");
            }
            JsonNode json = mapper.readTree(response.body());
            JsonNode rows = json.path("KeyStatisticList").path("row");
            if (!rows.isArray()) {
                String code = json.path("RESULT").path("CODE").asText("");
                return failure("ECOS", "통계 데이터를 받지 못했습니다. 인증키를 확인하세요." + (code.isBlank() ? "" : " (" + code + ")"));
            }
            List<Map<String, String>> indicators = new ArrayList<>();
            for (JsonNode row : rows) {
                indicators.add(Map.of(
                        "category", row.path("CLASS_NAME").asText(""),
                        "name", row.path("KEYSTAT_NAME").asText(""),
                        "period", row.path("CYCLE").asText(""),
                        "value", row.path("DATA_VALUE").asText(""),
                        "unit", row.path("UNIT_NAME").asText("")));
            }
            return Map.of("ok", true, "provider", "ECOS", "indicators", indicators, "count", indicators.size());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return failure("ECOS", "한국은행 요청이 중단되었습니다. 다시 시도하세요.");
        } catch (IOException | RuntimeException exception) {
            // 예외의 URL에는 인증키가 포함될 수 있어 화면이나 로그로 전달하지 않습니다.
            return failure("ECOS", "한국은행 API에 연결하지 못했습니다. 인터넷 연결과 인증키를 확인하세요.");
        }
    }

    public synchronized Map<String, Object> testGroq() {
        if (groqKey.isBlank()) return failure("Groq", "백엔드 .env에 GROQ_API_KEY를 입력하고 다시 실행하세요.");
        if (groqCachedAt != null && groqCachedResult != null
                && Duration.between(groqCachedAt, Instant.now()).compareTo(GROQ_CACHE_TIME) < 0) {
            return groqCachedResult;
        }
        LocalDate today = LocalDate.now(SEOUL);
        if (!today.equals(groqUsageDate)) {
            groqUsageDate = today;
            groqTestsToday = 0;
        }
        if (groqTestsToday >= GROQ_DAILY_TEST_LIMIT) {
            return failure("Groq", "오늘의 연결 테스트 횟수를 모두 사용했습니다. 내일 다시 시도하세요.");
        }
        groqTestsToday++;
        Map<String, Object> result = callGroq(GROQ_PROMPT);
        if (Boolean.TRUE.equals(result.get("ok"))) {
            groqCachedAt = Instant.now();
            groqCachedResult = result;
        }
        return result;
    }

    public Map<String, Object> analyzeSales(String storeId, int days, String question) {
        if (groqKey.isBlank()) return failure("Groq", "백엔드에 GROQ_API_KEY를 설정하고 서버를 다시 시작하세요.");
        if (days != 1 && days != 7 && days != 30) {
            return failure("Groq", "분석 기간은 하루, 7일, 한 달 중에서 선택하세요.");
        }
        if (question != null && question.length() > 500) {
            return failure("Groq", "추가 질문은 500자 이내로 입력하세요.");
        }

        LocalDate to = LocalDate.now(SEOUL);
        LocalDate from = to.minusDays(days - 1L);
        Map<String, Object> summary;
        try {
            summary = salesService.findSummary(from, to);
        } catch (RuntimeException exception) {
            return failure("Groq", "매출 데이터를 읽지 못했습니다. 데이터베이스 연결을 확인하세요.");
        }

        String requestedStoreId = storeId == null || storeId.isBlank() ? "all" : storeId.trim();
        Map<?, ?> selectedStore = null;
        if (!"all".equals(requestedStoreId)) {
            if (summary.get("stores") instanceof List<?> stores) {
                for (Object store : stores) {
                    if (store instanceof Map<?, ?> row && requestedStoreId.equals(String.valueOf(row.get("id")))) {
                        selectedStore = row;
                        break;
                    }
                }
            }
            if (selectedStore == null) return failure("Groq", "선택한 매장을 찾을 수 없습니다.");
        }

        Object totalSales = selectedStore == null ? summary.get("totalSales") : selectedStore.get("totalSales");
        Object orderCount = selectedStore == null ? summary.get("orderCount") : selectedStore.get("orderCount");
        if (!(orderCount instanceof Number count) || count.longValue() == 0) {
            return failure("Groq", "선택한 기간에 분석할 주문 데이터가 없습니다.");
        }

        StringBuilder context = new StringBuilder("조회 기간: ").append(from).append(" ~ ").append(to)
                .append("\n분석 대상: ").append(selectedStore == null ? "전체 매장" : selectedStore.get("name"))
                .append("\n매출: ").append(totalSales).append("원, 주문: ").append(orderCount).append("건");
        if (selectedStore != null) {
            context.append("\n이전 같은 길이의 기간 대비 매출 변화율: ")
                    .append(selectedStore.get("changeRate")).append("% (null이면 비교 데이터 없음)");
        } else if (summary.get("stores") instanceof List<?> stores) {
            for (Object store : stores) {
                if (store instanceof Map<?, ?> row) {
                    context.append("\n매장별: ").append(row.get("name"))
                            .append(", 매출 ").append(row.get("totalSales"))
                            .append("원, 주문 ").append(row.get("orderCount"))
                            .append("건, 이전 기간 대비 변화율 ").append(row.get("changeRate"))
                            .append("% (null이면 비교 데이터 없음)");
                }
            }
        }

        Object dailyRows = selectedStore == null ? summary.get("daily") : selectedStore.get("daily");
        if (dailyRows instanceof List<?> rows) {
            context.append("\n일별 매출과 주문:");
            for (Object item : rows) {
                if (item instanceof Map<?, ?> row) {
                    context.append("\n").append(row.get("date"))
                            .append(": ").append(row.get("sales")).append("원, ")
                            .append(row.get("orderCount")).append("건");
                }
            }
        }
        Object hourlyRows = selectedStore == null ? summary.get("hourly") : selectedStore.get("hourly");
        if (hourlyRows instanceof List<?> rows) {
            context.append("\n시간대별 매출 합계:");
            for (Object item : rows) {
                if (item instanceof Map<?, ?> row) {
                    context.append("\n").append(row.get("timeSlot"))
                            .append(": ").append(row.get("sales")).append("원");
                }
            }
        }

        String userQuestion = question == null || question.isBlank()
                ? "핵심 매출 변화와 실행할 수 있는 개선 방안을 알려줘."
                : question.trim();
        return callGroq("너는 카페 매출 분석가다. 아래 데이터베이스 수치만 관찰 사실로 사용해 한국어로 답하라. "
                + "먼저 핵심 요약, 다음에 수치로 확인되는 변화, 마지막에 실행 제안 2~3개를 짧게 작성하라. "
                + "외부 상권·날씨·고객 행동은 제공되지 않았으므로 원인으로 단정하지 말라. "
                + "추정은 추정이라고 표시하고, 현재 날짜의 매출은 하루가 끝나지 않은 중간값일 수 있음을 고려하라. "
                + "마크다운 표는 사용하지 말라.\n\n[DB 매출 데이터]\n"
                + context + "\n\n[관리자 질문]\n" + userQuestion);
    }

    public Map<String, Object> askGroq(String question) {
        if (groqKey.isBlank()) return failure("Groq", "백엔드 .env에 GROQ_API_KEY를 입력하고 다시 실행하세요.");
        if (question == null || question.isBlank() || question.length() > 500) {
            return failure("Groq", "질문을 1~500자로 입력하세요.");
        }
        LocalDate to = LocalDate.now(SEOUL);
        LocalDate from = to.minusDays(6);
        Map<String, Object> summary;
        try {
            summary = salesService.findSummary(from, to);
        } catch (RuntimeException exception) {
            return failure("Groq", "매출 데이터를 읽지 못했습니다. Spring Boot와 MySQL 연결을 확인하세요.");
        }
        StringBuilder context = new StringBuilder("조회 기간: ").append(from).append(" ~ ").append(to)
                .append("\n전체 매출: ").append(summary.get("totalSales"))
                .append("원, 주문: ").append(summary.get("orderCount")).append("건");
        Object stores = summary.get("stores");
        if (stores instanceof List<?> storeList) {
            for (Object store : storeList) {
                if (store instanceof Map<?, ?> row) {
                    context.append("\n매장: ").append(row.get("name"))
                            .append(", 매출: ").append(row.get("totalSales"))
                            .append("원, 주문: ").append(row.get("orderCount"))
                            .append("건, 이전 기간 대비 변화율: ").append(row.get("changeRate"))
                            .append("\n  일별 매출: ").append(row.get("daily"))
                            .append("\n  시간대별 매출: ").append(row.get("hourly"));
                }
            }
        }
        String systemPrompt = "당신은 Cafe Insight 매출 관리 사이트의 친절한 한국어 도움말 도우미입니다. "
                + "사용자는 사이트 사용법이나 매출에 관해 질문합니다. 질문에 먼저 직접 답하고, 쉬운 표현으로 2~5문장 이내로 설명하세요. "
                + "사이트 사용법은 아래 [사이트 안내]를 기준으로 설명하고 API, 서버 코드, 시연 데이터 같은 내부 구현 이야기는 사용자가 묻지 않는 한 꺼내지 마세요. "
                + "매출 질문에는 아래 제공된 수치와 기간만 사용하세요. 변화율은 오늘을 제외한 완료된 날짜끼리 비교합니다. "
                + "자료에 없는 값이나 원인은 만들어내지 말고, 확인할 수 없다고 분명히 말하세요. 필요하면 사용자가 어느 매장 또는 기간을 말하는지 짧게 물어보세요. "
                + "장황한 서론, 반복되는 결론, 마크다운 표는 쓰지 마세요.";
        String userPrompt = "[사이트 안내]\n"
                + "- 대시보드: 전체 매출과 매장별 요약을 확인합니다.\n"
                + "- 매출 분석·비교: 하루, 7일, 한 달을 선택하고 매장별 그래프를 볼 수 있습니다. 하루는 오늘의 주문을 시간대별 누적으로 표시하고, 7일과 한 달은 날짜별 매출을 표시합니다.\n"
                + "- 하루는 한국 시간 기준 오늘, 7일은 오늘 포함 7일, 한 달은 오늘 포함 30일입니다.\n"
                + "- 그래프 위 매장 선택에서 특정 지점 또는 전체 매장을 선택할 수 있습니다.\n"
                + "- 매출 자료는 약 30초 간격으로 다시 조회됩니다.\n"
                + "- AI 매출 분석은 매장별 최근 7일 매출을 분석합니다.\n"
                + "- 문의하기에서는 자주 묻는 질문을 확인하거나 이 질문 칸으로 추가 질문을 보낼 수 있습니다.\n\n"
                + "[최근 7일 매출 자료]\n" + context + "\n\n[사용자 질문]\n" + question.trim();
        return callGroq(systemPrompt, userPrompt);
    }

    private Map<String, Object> callGroq(String prompt) {
        return callGroq("당신은 카페 매출 분석 도우미입니다. 한국어로 간결하고 정확하게 답하세요.", prompt);
    }

    private Map<String, Object> callGroq(String systemPrompt, String prompt) {
        if (!groqModel.matches("[A-Za-z0-9._/-]+")) {
            return failure("Groq", "GROQ_MODEL 값이 올바르지 않습니다.");
        }
        try {
            String combinedPrompt = systemPrompt + "\n\n" + prompt;
            Map<String, Object> requestBody = new java.util.LinkedHashMap<>();
            requestBody.put("model", groqModel);
            requestBody.put("messages", List.of(Map.of("role", "user", "content", combinedPrompt)));
            requestBody.put("max_completion_tokens", 700);
            if (groqModel.equals("qwen/qwen3.8-27b")) {
                requestBody.put("reasoning_effort", "none");
                requestBody.put("reasoning_format", "hidden");
                requestBody.put("temperature", 0.7);
                requestBody.put("top_p", 0.8);
            } else {
                requestBody.put("temperature", 0.2);
            }
            String body = mapper.writeValueAsString(requestBody);
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.groq.com/openai/v1/chat/completions"))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + groqKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                String message = switch (response.statusCode()) {
                    case 400 -> "요청 형식이나 모델 설정을 확인하세요.";
                    case 401 -> "GROQ_API_KEY가 유효한지 확인하세요.";
                    case 403 -> "Groq 계정 또는 모델의 사용 권한을 확인하세요.";
                    case 404 -> "GROQ_MODEL 이름과 사용 가능 여부를 확인하세요.";
                    case 429 -> "무료 요청 한도에 도달했습니다. 잠시 후 다시 시도하세요.";
                    default -> "Groq 서비스 상태를 확인하세요.";
                };
                return failure("Groq", "Groq 응답 코드 " + response.statusCode() + "입니다. " + message);
            }
            String answer = mapper.readTree(response.body())
                    .path("choices").path(0).path("message").path("content").asText("").trim();
            if (answer.isBlank()) return failure("Groq", "응답은 왔지만 표시할 텍스트가 없습니다. 모델 설정을 확인하세요.");
            return Map.of("ok", true, "provider", "Groq", "model", groqModel, "answer", answer);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return failure("Groq", "Groq 요청이 중단되었습니다. 다시 시도하세요.");
        } catch (IOException | RuntimeException exception) {
            return failure("Groq", "Groq API에 연결하지 못했습니다. 인터넷 연결과 키를 확인하세요.");
        }
    }

    private Map<String, Object> failure(String provider, String message) {
        return Map.of("ok", false, "provider", provider, "message", message);
    }
}
