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

    public SalesAnalysisController(IntegrationService integrations) {
        this.integrations = integrations;
    }

    @PostMapping("/ai-sales")
    public Map<String, Object> analyze(@RequestBody AnalysisRequest request) {
        return integrations.analyzeSales(request.storeId(), request.days(), request.question());
    }

    public record AnalysisRequest(String storeId, int days, String question) {}
}
