package kr.cafeinsight.api.integration;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analyses")
public class SalesAnalysisController {
    private final IntegrationService integrations;
    private final DailySalesAnalysisService dailyAnalysis;

    public SalesAnalysisController(IntegrationService integrations, DailySalesAnalysisService dailyAnalysis) {
        this.integrations = integrations;
        this.dailyAnalysis = dailyAnalysis;
    }

    @PostMapping("/ai-sales")
    public Map<String, Object> analyze(@RequestBody AnalysisRequest request) {
        return integrations.analyzeSales(request.storeId(), request.days(), request.question());
    }

    @PostMapping("/ai-sales/daily")
    public Map<String, Object> daily(@RequestBody DailyAnalysisRequest request) {
        return dailyAnalysis.getOrCreate(request.storeId());
    }

    public record AnalysisRequest(String storeId, int days, String question) {}
    public record DailyAnalysisRequest(String storeId) {}
}
