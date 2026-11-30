package kr.cafeinsight.api.integration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import org.springframework.stereotype.Service;

/** Generates the daily summary once; follow-up questions still use the live AI endpoint. */
@Service
public class DailySalesAnalysisService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final DailySalesAnalysisRepository repository;
    private final IntegrationService integrations;

    public DailySalesAnalysisService(DailySalesAnalysisRepository repository, IntegrationService integrations) {
        this.repository = repository;
        this.integrations = integrations;
    }

    public synchronized Map<String, Object> getOrCreate(String storeId) {
        LocalDate today = LocalDate.now(SEOUL);
        String storeKey = storeId == null || storeId.isBlank() ? "all" : storeId.trim();
        if (storeKey.length() > 50) return Map.of("ok", false, "message", "매장 ID가 너무 깁니다.");
        try {
            Map<String, Object> saved = repository.find(today, storeKey);
            if (saved != null) return saved;
            Map<String, Object> generated = integrations.analyzeSales(storeKey, 1, null);
            if (!Boolean.TRUE.equals(generated.get("ok"))) return generated;
            repository.saveFirst(today, storeKey, String.valueOf(generated.get("answer")),
                    String.valueOf(generated.get("model")));
            return repository.find(today, storeKey);
        } catch (RuntimeException exception) {
            return Map.of("ok", false, "message", "오늘의 AI 분석을 저장하거나 읽지 못했습니다. 데이터베이스 연결을 확인하세요.");
        }
    }
}
