package pe.edu.upc.upcx.shared.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import org.springframework.context.MessageSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

/**
 * At most 30 account requests per minute for each address and route, so codes and passwords cannot be guessed in bulk.
 * The routes that send an email also share an hourly budget per address, so one connection cannot spend the daily mail quota.
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private static final Set<String> MAIL_ROUTES = Set.of("/api/auth/register", "/api/auth/resend", "/api/auth/forgot");
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(Clock.systemUTC(), 10_000);
    private final MessageSource messages;
    private final LocaleResolver locales;
    private final int mailRequestsPerHour;

    public AuthRateLimitFilter(MessageSource messages, LocaleResolver locales, int mailRequestsPerHour) {
        this.messages = messages;
        this.locales = locales;
        this.mailRequestsPerHour = mailRequestsPerHour;
    }

    boolean limited(String key) { return limiter.acquire(key, 30, Duration.ofMinutes(1)) > 0; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
        if (req.getMethod().equals("POST") && req.getRequestURI().startsWith("/api/auth/") && !req.getRequestURI().endsWith("/logout")) {
            if (limited(req.getRemoteAddr() + ":" + req.getRequestURI())) {
                refuse(req, res, 60, "auth.too_many_attempts");
                return;
            }
            if (MAIL_ROUTES.contains(req.getRequestURI())) {
                var wait = limiter.acquire(req.getRemoteAddr() + ":mail", mailRequestsPerHour, Duration.ofHours(1));
                if (wait > 0) {
                    refuse(req, res, wait, "auth.too_many_codes");
                    return;
                }
            }
        }
        chain.doFilter(req, res);
    }

    private void refuse(HttpServletRequest req, HttpServletResponse res, long retryAfter, String code) throws IOException {
        res.setStatus(429); res.setHeader("Retry-After", String.valueOf(retryAfter));
        res.setContentType("application/json");
        // Runs before the dispatcher, so the language comes from the same resolver the controllers use.
        var message = messages.getMessage(code, null, locales.resolveLocale(req));
        res.getOutputStream().write(("{\"message\":\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\",\"code\":\"" + code + "\"}")
            .getBytes(StandardCharsets.UTF_8));
    }
}
