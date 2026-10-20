package pe.edu.upc.upcx;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class SecurityConfig {
    @Bean
    org.springframework.security.core.userdetails.UserDetailsService unusedPasswordLogin() {
        return username -> { throw new org.springframework.security.core.userdetails.UsernameNotFoundException("Use institutional login"); };
    }
    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${upcx.web-origin}") List<String> origins) throws Exception {
        var cors = new CorsConfiguration();
        // Comma-separated exact origins; local development accepts both loopback spellings.
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-UPCX-Client"));
        cors.setAllowCredentials(true);
        cors.setExposedHeaders(List.of("X-Total-Count"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        // A required non-simple header plus exact-origin CORS blocks cross-site form/JS requests.
        // Authentication and participant authorization are enforced by the API services.
        return http.cors(c -> c.configurationSource(source)).csrf(c -> c.disable())
            .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(c -> c.anyRequest().permitAll())
            .addFilterBefore(new OncePerRequestFilter() {
                final Map<String, long[]> buckets = new HashMap<>();
                synchronized boolean limited(String key) {
                    long now = System.currentTimeMillis();
                    buckets.entrySet().removeIf(e -> now - e.getValue()[0] >= 60_000);
                    // Bound memory even if many source addresses make requests.
                    if (buckets.size() >= 10_000 && !buckets.containsKey(key)) return true;
                    var bucket = buckets.computeIfAbsent(key, unused -> new long[]{now, 0});
                    return ++bucket[1] > 30;
                }
                @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                    if (req.getMethod().equals("POST") && req.getRequestURI().startsWith("/api/auth/")
                        && !req.getRequestURI().endsWith("/logout")
                        && limited(req.getRemoteAddr() + ":" + req.getRequestURI())) {
                        res.setStatus(429); res.setHeader("Retry-After", "60");
                        res.setContentType("application/json");
                        res.getWriter().write("{\"message\":\"Demasiados intentos. Espera un minuto.\"}"); return;
                    }
                    if (!List.of("GET", "HEAD", "OPTIONS").contains(req.getMethod())
                        && !List.of("web", "mobile").contains(String.valueOf(req.getHeader("X-UPCX-Client")))) {
                        res.sendError(403); return;
                    }
                    chain.doFilter(req, res);
                }
            }, UsernamePasswordAuthenticationFilter.class).build();
    }
}
