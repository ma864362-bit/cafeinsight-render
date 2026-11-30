package kr.cafeinsight.api.auth;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuthRepository {
    public record Account(String email, String passwordHash, String role, Long storeId, String name, String storeName) {
        public Account withoutPassword() { return new Account(email, null, role, storeId, name, storeName); }
    }

    private final JdbcTemplate jdbc;
    private volatile boolean ready;

    public AuthRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Account> findAccount(String email) {
        ensureTables();
        return jdbc.query("""
                SELECT a.email, a.password_hash, a.account_role, a.store_id, a.display_name, s.store_name
                FROM APP_ACCOUNTS a LEFT JOIN STORES s ON s.store_id = a.store_id
                WHERE a.email = ? AND a.is_active = TRUE AND (a.store_id IS NULL OR s.status <> 'DELETED')
                """, (rs, row) -> new Account(rs.getString("email"), rs.getString("password_hash"),
                rs.getString("account_role"), (Long) rs.getObject("store_id"), rs.getString("display_name"),
                rs.getString("store_name")), email);
    }

    public Account findSession(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return null;
        ensureTables();
        List<Account> accounts = jdbc.query("""
                SELECT a.email, a.password_hash, a.account_role, a.store_id, a.display_name, s.store_name
                FROM APP_SESSIONS sess JOIN APP_ACCOUNTS a ON a.email = sess.email
                LEFT JOIN STORES s ON s.store_id = a.store_id
                WHERE sess.token_hash = ? AND sess.expires_at > ? AND a.is_active = TRUE
                  AND (a.store_id IS NULL OR s.status <> 'DELETED')
                """, (rs, row) -> new Account(rs.getString("email"), null, rs.getString("account_role"),
                (Long) rs.getObject("store_id"), rs.getString("display_name"), rs.getString("store_name")),
                PasswordVerifier.sha256(rawToken), Timestamp.valueOf(LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"))));
        return accounts.isEmpty() ? null : accounts.get(0);
    }

    public void saveSession(String token, String email, LocalDateTime expiresAt) {
        jdbc.update("INSERT INTO APP_SESSIONS (token_hash, email, expires_at) VALUES (?, ?, ?)",
                PasswordVerifier.sha256(token), email, Timestamp.valueOf(expiresAt));
    }

    public void deleteSession(String token) {
        if (token != null) jdbc.update("DELETE FROM APP_SESSIONS WHERE token_hash = ?", PasswordVerifier.sha256(token));
    }

    private synchronized void ensureTables() {
        if (ready) return;
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS APP_ACCOUNTS (
                    email VARCHAR(255) PRIMARY KEY,
                    password_hash VARCHAR(255) NOT NULL,
                    account_role VARCHAR(20) NOT NULL,
                    store_id BIGINT NULL,
                    display_name VARCHAR(100) NOT NULL,
                    is_active BOOLEAN NOT NULL DEFAULT TRUE,
                    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    FOREIGN KEY (store_id) REFERENCES STORES(store_id)
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS APP_SESSIONS (
                    token_hash CHAR(64) PRIMARY KEY,
                    email VARCHAR(255) NOT NULL,
                    expires_at DATETIME NOT NULL,
                    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    INDEX idx_app_sessions_expiry (expires_at),
                    FOREIGN KEY (email) REFERENCES APP_ACCOUNTS(email) ON DELETE CASCADE
                )
                """);
        jdbc.update("""
                INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
                VALUES ('admin@cafeinsight.kr', ?, 'ADMIN', NULL, '매장 관리자')
                """, "pbkdf2$120000$7f3151cf9fea8dec9f0d34784aed5816$ddbc93018cf08063d592379e3a8324be24b89749886fd0988abbec84921734e0");
        seedStaff("test1@cafeinsight.kr", "pbkdf2$120000$4890fba5cf1604fd2fe8109487a21eb3$242a09a3969ff3aa6997a49a6721f15203276df10869e2046af69f0d37c03fbf", "독립문역 1호점", "SEOUL-ALLEY-INDEPENDENCE-01");
        seedStaff("test2@cafeinsight.kr", "pbkdf2$120000$9c9e5487d38d1806cfbc41b06a7d2ec1$6ca2adbce8f6e7a4ba0389aba4bbeac5bcc5e74b55b38b6a3abb74fafcfedd47", "망원시장점", "SEOUL-TRADITIONAL-MANGWON");
        seedStaff("test3@cafeinsight.kr", "pbkdf2$120000$cef811f6b62971ad4b25ef8961f0f1a6$bd5ec56e89aaf4c9840b19df894fce3e5c50d18cb7551fd16d33dd9f5321a115", "강남역점", "SEOUL-DEVELOPED-GANGNAM");
        ready = true;
    }

    private void seedStaff(String email, String hash, String storeName, String areaCode) {
        jdbc.update("""
                INSERT IGNORE INTO APP_ACCOUNTS (email, password_hash, account_role, store_id, display_name)
                SELECT ?, ?, 'STAFF', s.store_id, ?
                FROM STORES s JOIN COMMERCIAL_AREAS a ON a.area_id = s.area_id
                WHERE a.area_code = ? AND s.status <> 'DELETED'
                ORDER BY s.store_id LIMIT 1
                """, email, hash, storeName + " 직원", areaCode);
    }
}
