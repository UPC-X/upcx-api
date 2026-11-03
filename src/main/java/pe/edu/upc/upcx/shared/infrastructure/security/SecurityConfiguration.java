package pe.edu.upc.upcx.shared.infrastructure.security;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.LocaleResolver;

@Configuration
public class SecurityConfiguration {
    @Bean
    UserDetailsService unusedPasswordLogin() {
        return username -> { throw new UsernameNotFoundException("Use institutional login"); };
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${upcx.web-origin}") List<String> origins,
                                 MessageSource messages, LocaleResolver locales,
                                 @Value("${upcx.rate-limits.auth-mail.limit:30}") int mailRequestsPerHour) throws Exception {
        var cors = new CorsConfiguration();
        // Comma-separated exact origins; local development accepts both loopback spellings.
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-UPCX-Client", "If-None-Match"));
        cors.setMaxAge(86400L);
        cors.setAllowCredentials(true);
        cors.setExposedHeaders(List.of("X-Total-Count", "X-Request-Id", "Retry-After", "ETag"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        // Sessions are opaque tokens checked by the IAM context, so Spring Security only applies the filters.
        return http.cors(c -> c.configurationSource(source)).csrf(c -> c.disable())
            .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(c -> c.anyRequest().permitAll())
            // The id comes first, so CORS, rate-limit and client-header refusals are logged and answered with it too.
            .addFilterBefore(new RequestIdFilter(), CorsFilter.class)
            .addFilterBefore(new AuthRateLimitFilter(messages, locales, mailRequestsPerHour), UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(new ClientHeaderFilter(), AuthRateLimitFilter.class)
            .build();
    }
}
