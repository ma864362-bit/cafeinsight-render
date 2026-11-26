package kr.cafeinsight.api.analysis;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controller: reports whether the optional Redis cache is reachable. */
@RestController
public class CacheStatusController {
    private final ExternalDataCache cache;

    public CacheStatusController(ExternalDataCache cache) {
        this.cache = cache;
    }

    @GetMapping("/api/cache/status")
    public Map<String, Object> status() {
        return cache.status();
    }
}
