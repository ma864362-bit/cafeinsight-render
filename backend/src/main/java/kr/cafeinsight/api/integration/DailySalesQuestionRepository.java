package kr.cafeinsight.api.integration;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Stores follow-up questions for one Seoul date and store selection. */
@Repository
public class DailySalesQuestionRepository {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;
    private volatile boolean tableReady;

    public DailySalesQuestionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> list(LocalDate date, String storeKey) {
        ensureTable();
        return jdbc.query("""
                SELECT question_id, question_number, question, answer, model, asked_at
                FROM DAILY_AI_SALES_QUESTIONS
                WHERE analysis_date = ? AND store_key = ?
                ORDER BY question_number DESC
                """, (rs, row) -> Map.<String, Object>of(
                "id", rs.getLong("question_id"),
                "questionNumber", rs.getInt("question_number"),
                "question", rs.getString("question"),
                "answer", rs.getString("answer"),
                "model", rs.getString("model"),
                "askedAt", rs.getTimestamp("asked_at").toLocalDateTime()
                        .atZone(SEOUL).toOffsetDateTime().toString()),
                Date.valueOf(date), storeKey);
    }

    public Map<String, Object> save(LocalDate date, String storeKey, String question, String answer, String model) {
        ensureTable();
        Integer nextNumber = jdbc.queryForObject("""
                SELECT COALESCE(MAX(question_number), 0) + 1
                FROM DAILY_AI_SALES_QUESTIONS
                WHERE analysis_date = ? AND store_key = ?
                """, Integer.class, Date.valueOf(date), storeKey);
        jdbc.update("""
                INSERT INTO DAILY_AI_SALES_QUESTIONS
                    (analysis_date, store_key, question_number, question, answer, model, asked_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, Date.valueOf(date), storeKey, nextNumber, question, answer, model,
                Timestamp.valueOf(LocalDateTime.now(SEOUL)));
        return jdbc.queryForObject("""
                SELECT question_id, question_number, question, answer, model, asked_at
                FROM DAILY_AI_SALES_QUESTIONS
                WHERE analysis_date = ? AND store_key = ? AND question_number = ?
                """, (rs, row) -> Map.<String, Object>of(
                "id", rs.getLong("question_id"),
                "questionNumber", rs.getInt("question_number"),
                "question", rs.getString("question"),
                "answer", rs.getString("answer"),
                "model", rs.getString("model"),
                "askedAt", rs.getTimestamp("asked_at").toLocalDateTime()
                        .atZone(SEOUL).toOffsetDateTime().toString()),
                Date.valueOf(date), storeKey, nextNumber);
    }

    private synchronized void ensureTable() {
        if (tableReady) return;
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS DAILY_AI_SALES_QUESTIONS (
                    question_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    analysis_date DATE NOT NULL,
                    store_key VARCHAR(50) NOT NULL,
                    question_number INT NOT NULL,
                    question TEXT NOT NULL,
                    answer LONGTEXT NOT NULL,
                    model VARCHAR(100) NOT NULL,
                    asked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    UNIQUE KEY uq_daily_ai_question_number (analysis_date, store_key, question_number),
                    INDEX idx_daily_ai_question_recent (analysis_date, store_key, question_id)
                )
                """);
        tableReady = true;
    }
}
