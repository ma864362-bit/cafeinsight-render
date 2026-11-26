package kr.cafeinsight.api.analysis;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** Model: optional shared cache for the external data used in the analysis page. */
@Service
public class ExternalDataCache {
    private static final String WEATHER_KEY_PREFIX = "cafeinsight:external:v1:weather:seoul:";
    public static final String ECONOMY_KEY = "cafeinsight:external:v1:economy";

    private static final Logger log = LoggerFactory.getLogger(ExternalDataCache.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final ObjectProvider<StringRedisTemplate> templates;
    private final ObjectMapper mapper;
    private final boolean enabled;

    public ExternalDataCache(ObjectProvider<StringRedisTemplate> templates, ObjectMapper mapper,
                             @Value("${app.redis.enabled:false}") boolean enabled) {
        this.templates = templates;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    public static String weatherKey() {
        return WEATHER_KEY_PREFIX + LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    public Map<String, Object> get(String key) {
        if (!enabled) return null;
        try {
            StringRedisTemplate redis = templates.getIfAvailable();
            if (redis == null) return null;
            String json = redis.opsForValue().get(key);
            return json == null ? null : mapper.readValue(json, MAP_TYPE);
        } catch (Exception exception) {
            log.warn("Redis cache read failed for {}: {}", key, exception.getClass().getSimpleName());
            return null;
        }
    }

    public void put(String key, Map<String, Object> value, Duration ttl) {
        if (!enabled || !Boolean.TRUE.equals(value.get("ok"))) return;
        try {
            StringRedisTemplate redis = templates.getIfAvailable();
            if (redis != null) redis.opsForValue().set(key, mapper.writeValueAsString(value), ttl);
        } catch (Exception exception) {
            log.warn("Redis cache write failed for {}: {}", key, exception.getClass().getSimpleName());
        }
    }

    public Map<String, Object> status() {
        if (!enabled) return Map.of("enabled", false, "connected", false);
        try {
            StringRedisTemplate redis = templates.getIfAvailable();
            if (redis == null) return Map.of("enabled", true, "connected", false);
            String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
            return Map.of("enabled", true, "connected", "PONG".equalsIgnoreCase(pong),
                    "weatherCached", Boolean.TRUE.equals(redis.hasKey(weatherKey())),
                    "economyCached", Boolean.TRUE.equals(redis.hasKey(ECONOMY_KEY)));
        } catch (Exception exception) {
            return Map.of("enabled", true, "connected", false);
        }
    }
}
