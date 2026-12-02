package kr.cafeinsight.api.auth;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Checks sessions at the API boundary, including requests made outside the React UI. */
@Component
public class AuthFilter extends OncePerRequestFilter {
    private final AuthService auth;

    public AuthFilter(AuthService auth) { this.auth = auth; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/") || "OPTIONS".equals(request.getMethod())
                || "/api/health".equals(path) || "/api/auth/login".equals(path)
                || "/api/auth/logout".equals(path)) {
            chain.doFilter(request, response);
            return;
        }
        AuthRepository.Account account;
        try { account = auth.session(AuthController.token(request)); }
        catch (RuntimeException exception) { response.sendError(503, "로그인 정보를 확인할 수 없습니다."); return; }
        if (account == null) { response.sendError(401, "로그인이 필요합니다."); return; }
        boolean staffRoute = path.equals("/api/staff/overview")
                || path.equals("/api/messages") || path.startsWith("/api/messages/")
                || path.equals("/api/auth/me") || path.equals("/api/auth/logout");
        if ("STAFF".equals(account.role()) && !staffRoute) {
            response.sendError(403, "직원 계정은 메시지만 사용할 수 있습니다.");
            return;
        }
        request.setAttribute("cafeActor", account);
        chain.doFilter(request, response);
    }
}
