package kr.cafeinsight.api.integration;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Stores the first successful AI summary for each Seoul date and store selection. */
@Repository
public class DailySalesAnalysisRepository {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;

    public DailySalesAnalysisRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> find(LocalDate date, String storeKey) {
        ensureTable();
        return jdbc.query("""
                SELECT answer, model, analyzed_at
                FROM DAILY_AI_SALES_ANALYSES
                WHERE analysis_date = ? AND store_key = ?
                """, rs -> {
            if (!rs.next()) return null;
            return Map.of("ok", true, "answer", rs.getString("answer"),
                    "model", rs.getString("model"), "analysisDate", date.toString(),
                    "storeId", storeKey,
                    "analyzedAt", rs.getTimestamp("analyzed_at").toLocalDateTime()
                            .atZone(SEOUL).toOffsetDateTime().toString());
        }, Date.valueOf(date), storeKey);
    }

    public void saveFirst(LocalDate date, String storeKey, String answer, String model) {
        ensureTable();
        jdbc.update("""
                INSERT IGNORE INTO DAILY_AI_SALES_ANALYSES
                    (analysis_date, store_key, answer, model, analyzed_at)
                VALUES (?, ?, ?, ?, ?)
                """, Date.valueOf(date), storeKey, answer, model,
                Timestamp.valueOf(LocalDateTime.now(SEOUL)));
    }

    private synchronized void ensureTable() {
        if (tableReady) return;
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS DAILY_AI_SALES_ANALYSES (
                    analysis_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    analysis_date DATE NOT NULL,
                    store_key VARCHAR(50) NOT NULL,
                    answer LONGTEXT NOT NULL,
                    model VARCHAR(100) NOT NULL,
                    analyzed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    UNIQUE KEY uq_daily_ai_sales_date_store (analysis_date, store_key)
                )
                """);
        tableReady = true;
    }

    private volatile boolean tableReady;
}
