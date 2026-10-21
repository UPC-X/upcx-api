package pe.edu.upc.upcx.shared.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

/** At most 30 account requests per minute for each address and route, so codes and passwords cannot be guessed in bulk. */
public class AuthRateLimitFilter extends OncePerRequestFilter {
    private final Map<String, long[]> buckets = new HashMap<>();
    private final MessageSource messages;
    private final LocaleResolver locales;

    public AuthRateLimitFilter(MessageSource messages, LocaleResolver locales) {
        this.messages = messages;
        this.locales = locales;
    }

    synchronized boolean limited(String key) {
        long now = System.currentTimeMillis();
        buckets.entrySet().removeIf(e -> now - e.getValue()[0] >= 60_000);
        // Bound memory even if many source addresses make requests.
        if (buckets.size() >= 10_000 && !buckets.containsKey(key)) return true;
        var bucket = buckets.computeIfAbsent(key, unused -> new long[]{now, 0});
        return ++bucket[1] > 30;
    }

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
