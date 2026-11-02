package pe.edu.upc.upcx.shared.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.i18n.FixedLocaleResolver;

class AuthRateLimitFilterTests {
    private static AuthRateLimitFilter filter(int mailRequestsPerHour) {
        var messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        return new AuthRateLimitFilter(messages, new FixedLocaleResolver(Locale.US), mailRequestsPerHour);
    }

    private static MockHttpServletResponse post(AuthRateLimitFilter filter, String route, String address) throws Exception {
        var request = new MockHttpServletRequest("POST", route);
        request.setRemoteAddr(address);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void theRoutesThatSendMailShareAnHourlyBudgetPerConnection() throws Exception {
        var filter = filter(2);
        assertThat(post(filter, "/api/auth/register", "198.51.100.1").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/auth/forgot", "198.51.100.1").getStatus()).isEqualTo(200);

        var refused = post(filter, "/api/auth/resend", "198.51.100.1");

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(Integer.parseInt(refused.getHeader("Retry-After"))).isBetween(3500, 3600);
        assertThat(refused.getContentAsString()).contains("auth.too_many_codes");
        assertThat(post(filter, "/api/auth/resend", "198.51.100.2").getStatus()).isEqualTo(200);
    }

    @Test
    void enteringStaysOutOfTheMailBudget() throws Exception {
        var filter = filter(1);
        post(filter, "/api/auth/register", "198.51.100.1");
        assertThat(post(filter, "/api/auth/forgot", "198.51.100.1").getStatus()).isEqualTo(429);

        assertThat(post(filter, "/api/auth/login", "198.51.100.1").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/auth/verify", "198.51.100.1").getStatus()).isEqualTo(200);
    }

    @Test
    void everyRouteKeepsItsLimitPerMinute() throws Exception {
        var filter = filter(1000);
        for (var attempt = 1; attempt <= 30; attempt++) {
            assertThat(post(filter, "/api/auth/login", "198.51.100.1").getStatus()).isEqualTo(200);
        }

        var refused = post(filter, "/api/auth/login", "198.51.100.1");

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("60");
        assertThat(refused.getContentAsString()).contains("auth.too_many_attempts");
    }
}
