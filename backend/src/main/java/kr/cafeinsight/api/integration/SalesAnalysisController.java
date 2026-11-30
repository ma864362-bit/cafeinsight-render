package kr.cafeinsight.api.integration;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analyses")
public class SalesAnalysisController {
    private final IntegrationService integrations;
    private final DailySalesAnalysisService dailyAnalysis;
    private final DailySalesQuestionService dailyQuestions;

    public SalesAnalysisController(IntegrationService integrations, DailySalesAnalysisService dailyAnalysis,
                                   DailySalesQuestionService dailyQuestions) {
        this.integrations = integrations;
        this.dailyAnalysis = dailyAnalysis;
        this.dailyQuestions = dailyQuestions;
    }

    @PostMapping("/ai-sales")
    public Map<String, Object> analyze(@RequestBody AnalysisRequest request) {
        return integrations.analyzeSales(request.storeId(), request.days(), request.question());
    }

    @PostMapping("/ai-sales/daily")
    public Map<String, Object> daily(@RequestBody DailyAnalysisRequest request) {
        return dailyAnalysis.getOrCreate(request.storeId());
    }

    @GetMapping("/ai-sales/daily/questions")
    public Map<String, Object> dailyQuestions(@RequestParam(defaultValue = "all") String storeId) {
        return dailyQuestions.list(storeId);
    }

    @PostMapping("/ai-sales/daily/questions")
    public Map<String, Object> askDailyQuestion(@RequestBody DailyQuestionRequest request) {
        return dailyQuestions.ask(request.storeId(), request.question());
    }

    public record AnalysisRequest(String storeId, int days, String question) {}
    public record DailyAnalysisRequest(String storeId) {}
    public record DailyQuestionRequest(String storeId, String question) {}
}
