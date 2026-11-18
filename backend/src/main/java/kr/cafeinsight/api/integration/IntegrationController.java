package kr.cafeinsight.api.integration;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/integrations")
public class IntegrationController {
    private final IntegrationService integrations;

    public IntegrationController(IntegrationService integrations) {
        this.integrations = integrations;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return integrations.status();
    }

    @GetMapping("/ecos/test")
    public Map<String, Object> testEcos() {
        return integrations.testEcos();
    }

    @PostMapping("/groq/test")
    public Map<String, Object> testGroq() {
        return integrations.testGroq();
    }

    @PostMapping("/groq/ask")
    public Map<String, Object> askGroq(@RequestBody Map<String, String> body) {
        return integrations.askGroq(body.get("question"));
    }
}
