package pe.edu.upc.upcx.shared.infrastructure.security;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.shared.domain.exceptions.RateLimitExceededException;

/** Visitor budget based on the server-resolved address, never a client-supplied header. */
@Component
public final class GuestSupportRateLimiter {
    private final FixedWindowRateLimiter limiter;
    private final int limit;
    private final Duration window;

    @Autowired
    public GuestSupportRateLimiter(@Value("${upcx.rate-limits.guest-support.limit:5}") int limit,
        @Value("${upcx.rate-limits.guest-support.window:1h}") Duration window) {
        this(Clock.systemUTC(), limit, window);
    }

    public GuestSupportRateLimiter(Clock clock, int limit, Duration window) {
        if (limit < 1 || window.toMillis() < 1) throw new IllegalArgumentException("The visitor budget must be positive");
        this.limiter = new FixedWindowRateLimiter(clock, 10_000);
        this.limit = limit;
        this.window = window;
    }

    public void require(String address) {
        var retryAfter = limiter.acquire(address, limit, window);
        if (retryAfter > 0) throw new RateLimitExceededException(retryAfter);
    }
}
