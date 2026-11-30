package kr.cafeinsight.api.auth;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    public static final String COOKIE = "cafeinsight_session";
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final SecureRandom random = new SecureRandom();
    private final AuthRepository accounts;

    public AuthService(AuthRepository accounts) { this.accounts = accounts; }

    public record Login(AuthRepository.Account account, String token) {}

    public Login login(String email, String password) {
        if (email == null || email.length() > 255 || password == null) throw invalidCredentials();
        var matches = accounts.findAccount(email.trim().toLowerCase());
        if (matches.isEmpty() || !PasswordVerifier.matches(password, matches.get(0).passwordHash())) {
            throw invalidCredentials();
        }
        byte[] tokenBytes = new byte[32];
        random.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        accounts.saveSession(token, matches.get(0).email(), LocalDateTime.now(SEOUL).plusDays(7));
        return new Login(matches.get(0).withoutPassword(), token);
    }

    public AuthRepository.Account session(String token) { return accounts.findSession(token); }
    public void logout(String token) { accounts.deleteSession(token); }

    public Map<String, Object> publicAccount(AuthRepository.Account account) {
        return Map.of("email", account.email(), "role", account.role(), "name", account.name(),
                "storeId", account.storeId() == null ? "" : account.storeId(),
                "storeName", account.storeName() == null ? "" : account.storeName());
    }

    private static ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호를 확인하세요.");
    }
}
