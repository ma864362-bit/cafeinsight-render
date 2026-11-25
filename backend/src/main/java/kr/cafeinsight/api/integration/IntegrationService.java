package kr.cafeinsight.api.integration;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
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

    /** Pulls the newest published observations from the BOK series used by this app. */
    public Map<String, Object> recentCafeEconomyIndicators() {
        if (ecosKey.isBlank()) return failure("ECOS", "BOK_ECOS_API_KEY를 백엔드 설정에 입력하세요.");
        YearMonth now = YearMonth.now(SEOUL);
        String monthlyFrom = now.minusMonths(36).format(DateTimeFormatter.ofPattern("yyyyMM"));
        String monthlyTo = now.format(DateTimeFormatter.ofPattern("yyyyMM"));
        List<Map<String, Object>> comparisons = new ArrayList<>();
        List<SeriesSpec> monthly = List.of(
                new SeriesSpec("소비자심리지수(CCSI)", "소비심리", "511Y002", "M", "FME", "99988"),
                new SeriesSpec("커피(외식) 소비자물가지수", "커피·외식 물가", "901Y009", "M", "K01133", null)
        );
        for (SeriesSpec spec : monthly) {
            comparisons.add(buildComparison(spec, monthlyFrom, monthlyTo));
        }

        String consumptionCode = "10122"; // Real private consumption, seasonally adjusted, quarter-on-quarter.
        if (consumptionCode != null) {
            String currentQuarter = String.format("%dQ%d", now.getYear(), (now.getMonthValue() - 1) / 3 + 1);
            String quarterFrom = (now.getYear() - 5) + "Q1";
            comparisons.add(buildComparison(
                    new SeriesSpec("실질 민간소비(전기비)", "민간소비", "200Y102", "Q", consumptionCode, null),
                    quarterFrom, currentQuarter));
        }

        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("ok", comparisons.stream().anyMatch(item -> item.get("currentValue") != null));
        result.put("provider", "한국은행 경제통계시스템(ECOS)");
        result.put("indicators", comparisons);
        result.put("count", comparisons.size());
        result.put("fetchedAt", Instant.now().toString());
        if (!Boolean.TRUE.equals(result.get("ok"))) result.put("message", "최신 경제지표를 가져오지 못했습니다. ECOS 인증키와 통계 항목을 확인하세요.");
        return result;
    }

    private Map<String, Object> buildComparison(SeriesSpec spec, String from, String to) {
        List<Map<String, String>> rows = queryEcosSeries(spec, from, to).stream()
                .filter(row -> row.get("period") != null && !row.get("value").isBlank())
                .sorted(java.util.Comparator.comparing(row -> row.get("period")))
                .toList();
        Map<String, String> prior = rows.size() >= 2 ? rows.get(rows.size() - 2) : null;
        Map<String, String> current = rows.isEmpty() ? null : rows.get(rows.size() - 1);
        String priorPeriod = prior == null ? null : prior.get("period");
        String targetPeriod = current == null ? null : current.get("period");
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("name", spec.name());
        result.put("category", spec.category());
        result.put("statCode", spec.statCode());
        result.put("cycle", spec.cycle());
        result.put("targetPeriod", targetPeriod);
        result.put("previousPeriod", priorPeriod);
        result.put("currentPeriod", current == null ? null : current.get("period"));
        result.put("previousValue", prior == null ? null : prior.get("value"));
        result.put("currentValue", current == null ? null : current.get("value"));
        result.put("value", current == null ? null : current.get("value"));
        result.put("unit", current != null ? current.get("unit") : prior != null ? prior.get("unit") : "");
        result.put("change", numericChange(prior == null ? null : prior.get("value"), current == null ? null : current.get("value")));
        result.put("period", periodLabel(targetPeriod, spec.cycle()));
        result.put("previousPeriodLabel", periodLabel(priorPeriod, spec.cycle()));
        if (current == null) result.put("message", "이 지표의 응답에 수치가 없습니다. 인증키·통계 항목 및 제공기관 상태를 확인하세요.");
        return result;
    }

    private List<Map<String, String>> queryEcosSeries(SeriesSpec spec, String from, String to) {
        try {
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString("https://ecos.bok.or.kr/api")
                    .pathSegment("StatisticSearch", ecosKey, "json", "kr", "1", "100",
                            spec.statCode(), spec.cycle(), from, to, spec.itemCode1());
            if (spec.itemCode2() != null && !spec.itemCode2().isBlank()) builder.pathSegment(spec.itemCode2());
            URI uri = builder.build().encode().toUri();
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) return List.of();
            JsonNode rows = mapper.readTree(response.body()).path("StatisticSearch").path("row");
            if (!rows.isArray()) return List.of();
            List<Map<String, String>> result = new ArrayList<>();
            for (JsonNode row : rows) {
                result.add(Map.of(
                        "period", row.path("TIME").asText(""),
                        "value", row.path("DATA_VALUE").asText(""),
                        "unit", row.path("UNIT_NAME").asText("")));
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (IOException | RuntimeException exception) {
            return List.of();
        }
    }

    private String findPrivateConsumptionItemCode() {
        try {
            URI uri = UriComponentsBuilder.fromUriString("https://ecos.bok.or.kr/api")
                    .pathSegment("StatisticItemList", ecosKey, "json", "kr", "1", "1000", "200Y102")
                    .build().encode().toUri();
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) return null;
            JsonNode rows = mapper.readTree(response.body()).path("StatisticItemList").path("row");
            if (!rows.isArray()) return null;
            for (JsonNode row : rows) {
                String name = row.path("ITEM_NAME").asText(row.path("ITEM_NAME1").asText(""));
                if (name.contains("민간소비")) {
                    String code = row.path("ITEM_CODE").asText(row.path("ITEM_CODE1").asText(""));
                    if (!code.isBlank()) return code;
                }
            }
            return null;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private static Double numericChange(String previous, String current) {
        try { return Math.round((Double.parseDouble(current) - Double.parseDouble(previous)) * 100.0) / 100.0; }
        catch (RuntimeException exception) { return null; }
    }

    private static String lastCompletedQuarter(YearMonth month) {
        int quarter = (month.getMonthValue() - 1) / 3 + 1;
        if (month.getMonthValue() % 3 != 0) quarter--;
        int year = month.getYear();
        if (quarter == 0) { quarter = 4; year--; }
        return year + "Q" + quarter;
    }

    private static String previousQuarter(String quarter) {
        int year = Integer.parseInt(quarter.substring(0, 4));
        int number = Integer.parseInt(quarter.substring(5));
        if (number == 1) return (year - 1) + "Q4";
        return year + "Q" + (number - 1);
    }

    private static String periodLabel(String period, String cycle) {
        if ("M".equals(cycle) && period != null && period.length() == 6) {
            return period.substring(0, 4) + "년 " + Integer.parseInt(period.substring(4)) + "월";
        }
        if ("Q".equals(cycle) && period != null && period.length() == 6) {
            return period.substring(0, 4) + "년 " + period.substring(5) + "분기";
        }
        return period == null ? "" : period;
    }

    private record SeriesSpec(String name, String category, String statCode, String cycle,
                              String itemCode1, String itemCode2) {}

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
                ? (days == 1
                        ? "오늘 현재까지 실제 매출과 주문 흐름을 요약하고, 매출이 집중된 시간대와 오늘 운영에 참고할 점을 알려줘."
                        : "핵심 매출 변화와 실행할 수 있는 개선 방안을 알려줘.")
                : question.trim();
        return callGroq("너는 카페 매출 분석가다. 아래 데이터베이스 수치만 관찰 사실로 사용해 한국어로 답하라. "
                + "먼저 핵심 요약, 다음에 수치로 확인되는 변화, 마지막에 실행 제안 2~3개를 짧게 작성하라. "
                + "외부 상권·날씨·고객 행동은 제공되지 않았으므로 원인으로 단정하지 말라. "
                + (days == 1
                        ? "분석은 조회 기간에 적힌 오늘 하루의 실제 DB 매출과 시간대별 자료만 사용하라. 오늘은 진행 중인 하루이므로 현재까지의 누계라고 밝히고, 하루 전체 매출처럼 말하거나 없는 시간대의 주문을 추정하지 말라. 시간대 데이터가 없으면 그 사실을 말하라. "
                        : "추정은 추정이라고 표시하고, 현재 날짜의 매출은 하루가 끝나지 않은 중간값일 수 있음을 고려하라. ")
                + "마크다운 표는 사용하지 말라.\n\n[DB 매출 데이터]\n"
                + context + "\n\n[관리자 질문]\n" + userQuestion);
    }

    public Map<String, Object> askGroq(String question) {
        if (question == null || question.isBlank() || question.length() > 500) {
            return failure("Groq", "질문을 1~500자로 입력하세요.");
        }
        Map<String, Object> siteHelp = answerStoreManagementQuestion(question);
        if (siteHelp != null) return siteHelp;
        if (groqKey.isBlank()) return failure("Groq", "백엔드 .env에 GROQ_API_KEY를 입력하고 다시 실행하세요.");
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
                            .append(", 위치: ").append(row.get("region"))
                            .append(", 상권 유형: ").append(row.get("areaType"))
                            .append(", 매출: ").append(row.get("totalSales"))
                            .append("원, 주문: ").append(row.get("orderCount"))
                            .append("건, 이전 기간 대비 변화율: ").append(row.get("changeRate"))
                            .append("\n  일별 매출: ").append(row.get("daily"))
                            .append("\n  시간대별 매출: ").append(row.get("hourly"));
                }
            }
        }
        String systemPrompt = "당신은 Cafe Insight 매장 관리 사이트의 한국어 사용 안내 및 매출 도우미입니다. "
                + "사용자가 기능을 물으면 해당 메뉴와 버튼, 필요한 입력, 결과를 쉬운 순서로 설명하세요. 먼저 질문에 직접 답하고 2~6문장 또는 짧은 단계로 쓰세요. "
                + "내부 API, 코드, 모델 설정, 서버 구현은 사용자가 묻지 않는 한 설명하지 마세요. "
                + "이 도우미는 화면을 직접 조작하거나 매장을 등록·삭제하거나 알림 상태를 변경할 수 없습니다. 그런 요청에는 수행했다고 말하지 말고 해당 화면에서 사용자가 할 일을 안내하세요. "
                + "매출 수치는 아래 최근 7일 자료에 있는 값만 사용하고 기간을 함께 말하세요. 오늘은 진행 중이므로 변화율 비교에서 제외합니다. "
                + "자료에 없는 사실이나 원인을 만들지 말고 확인할 수 없다고 알려주세요. 외부요인 분석은 주변 환경을 바탕으로 한 가설이며 실시간 유동인구·경쟁 매장·날씨 측정값이 아닙니다. "
                + "메시지 답글은 상대방에게 전송되지 않고 화면에만 표시됩니다. 마크다운 표, 장황한 서론, 반복 설명은 피하세요.";
        String userPrompt = "[Cafe Insight 기능 안내]\n"
                + "1. 로그인: 이메일과 비밀번호를 입력해 로그인하고, 왼쪽 아래 프로필 또는 상단에서 로그아웃합니다. 로그인한 탭에서 새로고침하면 현재 페이지로 돌아옵니다. 현재 로그인 화면은 이메일 형식과 비밀번호 입력 여부만 확인하며 실제 계정 인증·회원가입은 제공하지 않습니다.\n"
                + "2. 통합 대시보드: 전체 매출, 주문 수, 평균 주문 금액, 관리 매장 수, 매장별 매출 요약을 봅니다. 지도에서 매장 위치를 확인하고 최근 알림을 열 수 있습니다.\n"
                + "3. 매장 관리: ‘매장 추가’를 누르고 매장명, 주소·위치, 관리자 이름, 영업 시간을 입력한 뒤 ‘매장 등록’을 누릅니다. 매장 코드는 자동 생성됩니다. 삭제하려면 ‘매장 삭제’에서 지점을 선택하고 ‘선택한 매장 삭제’를 누릅니다. 기본 매장 세 곳은 삭제할 수 없습니다. 추가 매장은 목록에서 숨겨지고 과거 매출 기록은 보존됩니다. 매장 목록, 상세 정보, 지도도 이 메뉴에서 확인합니다.\n"
                + "4. 매출 분석·비교: 하루·7일·한 달을 선택하고 전체 또는 특정 매장을 고릅니다. 하루는 한국 시간 오늘의 15분 누적 막대이며 미래 시간은 숨깁니다. 7일은 오늘 포함 7일, 한 달은 오늘 포함 30일의 날짜별 막대입니다. 자료는 약 30초마다 다시 조회됩니다. 아래에서 매장별 매출 비교, 최근 주문, 오늘 전체 매출도 확인합니다. 변화율은 오늘을 뺀 완료 날짜와 직전 같은 길이의 완료 기간을 비교합니다. 이전 자료가 부족하면 변화율이 나오지 않습니다.\n"
                + "5. 외부요인 분석: 지점 주변 장소와 방문 목적을 바탕으로 운영 아이디어를 보여줍니다. 참고용 가설이며 실시간 유동인구, 경쟁 매장, 날씨를 측정한 결과는 아닙니다.\n"
                + "6. AI 매출 분석: 전체 또는 특정 매장을 선택하면 오늘의 실제 DB 매출과 시간대별 흐름을 바탕으로 AI 분석이 표시됩니다. 추가 질문을 입력해 ‘오늘 매출 다시 분석’을 누를 수도 있습니다. 오늘은 진행 중인 누계입니다.\n"
                + "7. 메시지: 항목을 선택해 받은 내용을 읽습니다. 답글은 상대방에게 전송되지 않고 화면에만 표시됩니다.\n"
                + "8. 알림: 09시부터 23시까지 매 정각, 매장별 직전 두 시간의 주문 매출을 비교합니다. 두 시간 모두 매출이 있고 금액이 다를 때 알림을 만듭니다. 빨간 숫자는 읽지 않은 알림 수입니다. 알림을 누르면 읽음 처리되고, ‘모두 읽음 처리’로 한꺼번에 처리할 수 있습니다. 서버가 잠들어 놓친 구간은 다시 깨어나 알림을 조회할 때 보충합니다.\n"
                + "9. 문의하기: 자주 묻는 질문을 펼쳐 읽거나 아래 질문 칸에 질문을 입력하고 ‘질문하기’를 누릅니다.\n"
                + "10. 지도: 대시보드와 매장 관리에서 매장 위치를 확인합니다. 카카오 지도 표시에는 JavaScript 키와 허용 도메인 설정이 필요합니다.\n"
                + "사용자가 매장 추가·삭제, 알림 읽음 처리 등 직접 실행을 요청하면 AI가 처리했다고 말하지 말고 메뉴 경로를 안내하세요.\n\n"
                + "[최근 7일 매출 자료]\n" + context + "\n\n[사용자 질문]\n" + question.trim();
        return callGroq(systemPrompt, userPrompt);
    }

    private Map<String, Object> answerStoreManagementQuestion(String question) {
        String normalized = question.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("\\s+", "")
                .replaceAll("[?!.,·…~]", "");
        boolean asksAdd = normalized.contains("매장추가") || normalized.contains("매장을추가")
                || normalized.contains("매장등록") || normalized.contains("매장을등록")
                || normalized.contains("지점추가") || normalized.contains("지점을추가")
                || normalized.contains("지점등록") || normalized.contains("새매장");
        boolean asksDelete = normalized.contains("매장삭제") || normalized.contains("매장을삭제")
                || normalized.contains("매장제거") || normalized.contains("지점삭제")
                || normalized.contains("지점을삭제") || normalized.contains("지점제거")
                || normalized.contains("삭제할수있") || normalized.contains("삭제방법");
        if (!asksAdd && !asksDelete) return null;

        StringBuilder answer = new StringBuilder();
        if (asksAdd) {
            answer.append("매장을 추가하려면 왼쪽 메뉴에서 ‘매장 관리’를 열고 ‘매장 추가’를 누르세요. ")
                    .append("매장명, 주소·위치, 관리자 이름, 영업 시간을 입력한 뒤 ‘매장 등록’을 누르면 됩니다. ")
                    .append("매장 코드는 자동으로 만들어집니다.");
        }
        if (asksDelete) {
            if (answer.length() > 0) answer.append("\n\n");
            answer.append("매장을 삭제하려면 ‘매장 관리’에서 ‘매장 삭제’를 누르고 삭제할 추가 매장을 선택한 다음 ")
                    .append("‘선택한 매장 삭제’를 누르세요. 처음 등록된 기본 매장 세 곳은 삭제할 수 없습니다. ")
                    .append("삭제한 추가 매장은 목록에서 숨겨지고 과거 매출 기록은 보존됩니다.");
        }
        answer.append("\nAI가 화면에서 직접 등록·삭제를 실행하지는 않으므로 위 순서대로 매장 관리 화면에서 진행해 주세요.");
        return Map.of("ok", true, "provider", "CafeInsight 안내", "model", "사이트 기능 안내", "answer", answer.toString());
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
