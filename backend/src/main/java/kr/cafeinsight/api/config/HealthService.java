package kr.cafeinsight.api.config;

import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Model/service for checking that the database connection is responsive. */
@Service
public class HealthService {
    private final JdbcTemplate jdbc;

    public HealthService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> check() {
        jdbc.queryForObject("SELECT 1", Integer.class);
        return Map.of("ok", true, "database", "mysql");
    }
}
