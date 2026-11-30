package kr.cafeinsight.api.config;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

@Configuration
public class OpenApiConfig {
    @Bean
    OpenAPI cafeInsightOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("CafeInsight API")
                .version("1.0.0")
                .description("실제 구현된 API와 향후 구현 예정 API를 함께 안내합니다. '예정 API'는 문서 예시이며 현재 서버에 구현되어 있지 않습니다."));
    }

    @Bean
    OpenApiCustomizer apiDescriptions() {
        return openApi -> {
            describeExisting(openApi, "/api/health", "get", "서버 및 MySQL 연결 확인", "DB에 SELECT 1을 실행해 서버와 데이터베이스 연결 상태를 확인합니다.", "시스템");
            describeExisting(openApi, "/api/stores", "get", "매장 목록 조회", "등록된 매장 목록을 조회합니다.", "매장");
            describeExisting(openApi, "/api/stores", "post", "매장 등록", "매장 정보를 등록합니다. 성공하면 201 응답을 반환합니다.", "매장");
            describeExisting(openApi, "/api/stores/{id}", "delete", "매장 삭제", "매장 ID에 해당하는 매장을 삭제합니다.", "매장");
            describeExisting(openApi, "/api/sales", "get", "기간별 매출 조회", "from부터 to까지 매장별 일별 매출 및 그래프용 합계 데이터를 조회합니다. 날짜 형식은 YYYY-MM-DD입니다.", "매출");
            describeExisting(openApi, "/api/sales/benchmarks", "get", "연도별 상권 매출 기준 조회", "선택한 연도의 상권별 커피·음료 매출 기준 데이터를 조회합니다.", "매출");
            describeExisting(openApi, "/api/orders", "get", "최근 주문 및 오늘 매장별 합계 조회", "오늘의 시연 주문 목록과 매장별 오늘 매출·주문 건수를 조회합니다.", "주문");
            describeExisting(openApi, "/api/orders/demo-date", "post", "시연 주문 날짜 맞추기", "시연 주문 데이터를 현재 날짜 기준으로 맞춥니다.", "주문");
            describeExisting(openApi, "/api/weather/test", "get", "기상청 단기예보 API 연결 테스트", "격자 좌표(nx, ny)의 단기예보 조회 서비스 연결을 테스트합니다.", "외부 연동");
            describeExisting(openApi, "/api/integrations/status", "get", "외부 API 키 설정 상태", "한국은행 ECOS와 Groq 키의 설정 여부만 반환합니다. 키 값은 반환하지 않습니다.", "외부 연동");
            describeExisting(openApi, "/api/integrations/ecos/test", "get", "한국은행 ECOS 연결 테스트", "한국은행 주요 경제지표를 조회합니다.", "외부 연동");
            describeExisting(openApi, "/api/integrations/groq/test", "post", "Groq 연결 테스트", "시험 질문으로 AI 응답을 확인합니다.", "외부 연동");
            describeExisting(openApi, "/api/integrations/groq/ask", "post", "Groq 매출 질문", "최근 7일 매출 요약과 질문을 Groq에 보내 답변을 받습니다.", "AI 분석");
            describeExisting(openApi, "/api/analyses/external-factors", "get", "날씨·경제지표 기반 외부요인 분석", "서울 대표 격자 기상청 단기예보, 한국은행 주요 경제지표, 매장 선택을 묶어 표시합니다. 두 외부자료로 매출 인과를 단정하지 않습니다.", "외부요인 분석");
            describeExisting(openApi, "/api/analyses/ai-sales", "post", "AI 매출 분석 요청", "선택한 매장과 1·7·30일 DB 매출을 Groq에 보내 분석 결과를 받습니다.", "AI 분석");
            addPlanned(openApi, "/api/ai/chat", "post", "AI에게 매출 질문 (예정)", "예정 API입니다. 질문과 선택한 매장 정보를 받아 AI 답변을 반환하도록 설계할 예정입니다.", "AI 질문 (예정)");
            describeExisting(openApi, "/api/auth/login", "post", "로그인", "관리자·직원 계정을 확인하고 세션 쿠키를 발급합니다.", "인증");
            describeExisting(openApi, "/api/auth/me", "get", "현재 계정", "현재 로그인한 계정의 권한과 매장을 반환합니다.", "인증");
            describeExisting(openApi, "/api/auth/logout", "post", "로그아웃", "현재 로그인 세션을 종료합니다.", "인증");
            describeExisting(openApi, "/api/messages", "get", "대화 매장 목록", "관리자는 전체 매장, 직원은 자기 매장만 조회합니다.", "메시지");
            describeExisting(openApi, "/api/messages/{storeId}", "get", "매장 대화 조회", "선택한 매장의 대화 내용을 가져오고 수신 메시지를 읽음 처리합니다.", "메시지");
            describeExisting(openApi, "/api/messages", "post", "메시지 전송", "관리자와 직원의 대화·건의를 저장합니다.", "메시지");
            describeExisting(openApi, "/api/staff/overview", "get", "직원 매장 현황", "로그인한 직원의 매장 정보, 기간별 매출, 오늘 주문만 반환합니다.", "직원");
            describeExisting(openApi, "/api/notifications", "get", "한 시간 매출 알림 목록", "07:00~23:00 주문 중 완료된 한 시간 구간을 비교하고 놓친 구간을 채워 알림을 반환합니다.", "알림");
            describeExisting(openApi, "/api/notifications/{id}/read", "patch", "알림 읽음 처리", "지정한 알림의 읽음 시각을 DB에 저장합니다.", "알림");
            describeExisting(openApi, "/api/notifications/read-all", "post", "모든 알림 읽음 처리", "현재 읽지 않은 알림을 모두 읽음으로 변경합니다.", "알림");
        };
    }

    private void describeExisting(OpenAPI api, String path, String method, String summary, String description, String tag) {
        PathItem item = api.getPaths().get(path);
        if (item == null) return;
        Operation operation = operation(item, method);
        if (operation != null) operation.summary(summary).description(description).tags(List.of(tag));
    }

    private Operation operation(PathItem item, String method) {
        return switch (method) {
            case "get" -> item.getGet();
            case "post" -> item.getPost();
            case "delete" -> item.getDelete();
            case "patch" -> item.getPatch();
            default -> null;
        };
    }

    private void addPlanned(OpenAPI api, String path, String method, String summary, String description, String tag) {
        Schema<?> responseSchema = new Schema<>().type("object").addProperty("status", new Schema<>().type("string").example("planned"))
                .addProperty("message", new Schema<>().type("string").example("아직 구현되지 않은 예정 API입니다."));
        ApiResponse response = new ApiResponse().description("예정 API — 현재 서버에 구현되어 있지 않아 호출하면 404가 반환됩니다.")
                .content(new Content().addMediaType("application/json", new MediaType().schema(responseSchema)));
        Operation operation = new Operation().summary(summary).description(description)
                .tags(List.of(tag)).responses(new ApiResponses().addApiResponse("501", response));
        PathItem item = new PathItem();
        switch (method) {
            case "get" -> item.setGet(operation);
            case "post" -> item.setPost(operation);
            case "patch" -> item.setPatch(operation);
            default -> throw new IllegalArgumentException("Unsupported planned method: " + method);
        }
        api.path(path, item);
    }
}
