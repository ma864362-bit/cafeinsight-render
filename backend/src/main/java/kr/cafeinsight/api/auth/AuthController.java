package kr.cafeinsight.api.auth;

import java.time.Duration;
import java.util.Map;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        AuthService.Login loggedIn = auth.login(request.email(), request.password());
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(loggedIn.token(), servletRequest, null))
                .body(auth.publicAccount(loggedIn.account()));
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        return auth.publicAccount((AuthRepository.Account) request.getAttribute("cafeActor"));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest request) {
        auth.logout(token(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", request, Duration.ZERO))
                .body(Map.of("ok", true));
    }

    static String token(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) if (AuthService.COOKIE.equals(cookie.getName())) return cookie.getValue();
        return null;
    }

    private static String cookie(String token, HttpServletRequest request, Duration age) {
        boolean secure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
        var builder = ResponseCookie.from(AuthService.COOKIE, token).httpOnly(true).secure(secure)
                .sameSite("Lax").path("/");
        if (age != null) builder.maxAge(age);
        return builder.build().toString();
    }

    public record LoginRequest(String email, String password) {}
}
