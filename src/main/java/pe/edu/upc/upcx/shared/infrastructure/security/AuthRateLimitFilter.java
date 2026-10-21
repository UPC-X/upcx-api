package pe.edu.upc.upcx.shared.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.MessageSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

/** At most 30 account requests per minute for each address and route, so codes and passwords cannot be guessed in bulk. */
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(Clock.systemUTC(), 10_000);
    private final MessageSource messages;
    private final LocaleResolver locales;

    public AuthRateLimitFilter(MessageSource messages, LocaleResolver locales) {
        this.messages = messages;
        this.locales = locales;
    }

    boolean limited(String key) { return limiter.acquire(key, 30, Duration.ofMinutes(1)) > 0; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
        if (req.getMethod().equals("POST") && req.getRequestURI().startsWith("/api/auth/")
            && !req.getRequestURI().endsWith("/logout")
            && limited(req.getRemoteAddr() + ":" + req.getRequestURI())) {
            res.setStatus(429); res.setHeader("Retry-After", "60");
            res.setContentType("application/json");
            // Runs before the dispatcher, so the language comes from the same resolver the controllers use.
            var code = "auth.too_many_attempts";
            var message = messages.getMessage(code, null, locales.resolveLocale(req));
            res.getOutputStream().write(("{\"message\":\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\",\"code\":\"" + code + "\"}")
                .getBytes(StandardCharsets.UTF_8));
            return;
        }
        chain.doFilter(req, res);
    }
}
