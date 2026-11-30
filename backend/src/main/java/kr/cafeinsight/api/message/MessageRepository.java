package kr.cafeinsight.api.message;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MessageRepository {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;
    private volatile boolean ready;

    public MessageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Map<String, Object>> stores(Long onlyStoreId, String receiverRole) {
        ensureTable();
        return jdbc.query("""
                SELECT s.store_id, s.store_name,
                       (SELECT m.body FROM STORE_MESSAGES m WHERE m.store_id = s.store_id
                        ORDER BY m.message_id DESC LIMIT 1) AS last_body,
                       (SELECT COUNT(*) FROM STORE_MESSAGES m WHERE m.store_id = s.store_id
                        AND m.sender_role <> ? AND m.read_at IS NULL) AS unread_count
                FROM STORES s WHERE s.status <> 'DELETED' AND (? IS NULL OR s.store_id = ?)
                ORDER BY s.store_id
                """, (rs, row) -> Map.<String, Object>of(
                "id", rs.getLong("store_id"), "name", rs.getString("store_name"),
                "lastMessage", rs.getString("last_body") == null ? "아직 대화가 없습니다." : rs.getString("last_body"),
                "unreadCount", rs.getInt("unread_count")), receiverRole, onlyStoreId, onlyStoreId);
    }

    public boolean storeExists(long storeId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM STORES WHERE store_id = ? AND status <> 'DELETED'",
                Integer.class, storeId);
        return count != null && count > 0;
    }

    public List<Map<String, Object>> messages(long storeId) {
        ensureTable();
        return jdbc.query("""
                SELECT message_id, sender_role, sender_email, message_kind, body, created_at
                FROM STORE_MESSAGES WHERE store_id = ? ORDER BY message_id ASC
                """, (rs, row) -> Map.<String, Object>of(
                "id", rs.getLong("message_id"), "senderRole", rs.getString("sender_role"),
                "senderEmail", rs.getString("sender_email"), "kind", rs.getString("message_kind"),
                "body", rs.getString("body"), "createdAt", rs.getTimestamp("created_at")
                        .toLocalDateTime().atZone(SEOUL).toOffsetDateTime().toString()), storeId);
    }

    public void markRead(long storeId, String receiverRole) {
        ensureTable();
        jdbc.update("UPDATE STORE_MESSAGES SET read_at = ? WHERE store_id = ? AND sender_role <> ? AND read_at IS NULL",
                Timestamp.valueOf(LocalDateTime.now(SEOUL)), storeId, receiverRole);
    }

    public void save(long storeId, String email, String role, String kind, String body) {
        ensureTable();
        jdbc.update("""
                INSERT INTO STORE_MESSAGES (store_id, sender_email, sender_role, message_kind, body, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, storeId, email, role, kind, body, Timestamp.valueOf(LocalDateTime.now(SEOUL)));
    }

    private synchronized void ensureTable() {
        if (ready) return;
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS STORE_MESSAGES (
                    message_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    store_id BIGINT NOT NULL,
                    sender_email VARCHAR(255) NOT NULL,
                    sender_role VARCHAR(20) NOT NULL,
                    message_kind VARCHAR(20) NOT NULL DEFAULT 'CHAT',
                    body TEXT NOT NULL,
                    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    read_at DATETIME NULL,
                    INDEX idx_store_messages_recent (store_id, message_id),
                    FOREIGN KEY (store_id) REFERENCES STORES(store_id)
                )
                """);
        ready = true;
    }
}
