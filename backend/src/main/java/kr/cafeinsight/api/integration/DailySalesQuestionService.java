package kr.cafeinsight.api.integration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** Keeps follow-up replies for the current day without changing the fixed daily summary. */
@Service
public class DailySalesQuestionService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final DailySalesQuestionRepository repository;
    private final IntegrationService integrations;

    public DailySalesQuestionService(DailySalesQuestionRepository repository, IntegrationService integrations) {
        this.repository = repository;
        this.integrations = integrations;
    }

    public Map<String, Object> list(String storeId) {
        LocalDate date = LocalDate.now(SEOUL);
        String key = storeKey(storeId);
        if (key == null) return error("매장 ID가 너무 깁니다.");
        try {
            return Map.of("ok", true, "items", repository.list(date, key));
        } catch (RuntimeException exception) {
            return error("추가 질문 기록을 읽지 못했습니다. 데이터베이스 연결을 확인하세요.");
        }
    }

    public synchronized Map<String, Object> ask(String storeId, String question) {
        String key = storeKey(storeId);
        if (key == null) return error("매장 ID가 너무 깁니다.");
        if (question == null || question.isBlank() || question.length() > 500) {
            return error("질문을 1~500자로 입력하세요.");
        }
        LocalDate date = LocalDate.now(SEOUL);
        Map<String, Object> response = integrations.analyzeSales(key, 1, question.trim());
        if (!Boolean.TRUE.equals(response.get("ok"))) return response;
        try {
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    Map<String, Object> saved = repository.save(date, key, question.trim(),
                            String.valueOf(response.get("answer")), String.valueOf(response.get("model")));
                    return Map.of("ok", true, "item", saved);
                } catch (DuplicateKeyException retry) {
                    // Another server wrote this number first. Read the new maximum and retry.
                }
            }
            return error("질문 번호를 저장하지 못했습니다. 다시 시도하세요.");
        } catch (RuntimeException exception) {
            return error("답변을 저장하지 못했습니다. 데이터베이스 연결을 확인하세요.");
        }
    }

    private static String storeKey(String storeId) {
        String key = storeId == null || storeId.isBlank() ? "all" : storeId.trim();
        return key.length() <= 50 ? key : null;
    }

    private static Map<String, Object> error(String message) {
        return Map.of("ok", false, "message", message);
    }
}
