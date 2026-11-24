package kr.cafeinsight.api.config;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controller: exposes the health-check API without direct database access. */
@RestController
public class HealthController {
    private final HealthService health;

    public HealthController(HealthService health) {
        this.health = health;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        return health.check();
    }
}
