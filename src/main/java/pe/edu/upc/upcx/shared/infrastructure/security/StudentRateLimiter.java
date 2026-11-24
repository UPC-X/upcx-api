package pe.edu.upc.upcx.shared.infrastructure.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.shared.domain.exceptions.RateLimitExceededException;

/** A student's budget is shared across sessions and resource ids, independently for each write category. */
@Component
public class StudentRateLimiter {
    public enum Category { MESSAGES, REPORTS, SUPPORT, EVIDENCE, IMAGES, ANALYTICS }
    public record Policy(int limit, Duration window) {
        public Policy {
            if (limit < 1 || window.toMillis() < 1) throw new IllegalArgumentException("The request limit and window must be positive");
        }
    }
    private final FixedWindowRateLimiter limiter;
    private final Map<Category, Policy> policies;

    @Autowired
    public StudentRateLimiter(@Value("${upcx.rate-limits.messages.limit:60}") int messages,
        @Value("${upcx.rate-limits.messages.window:1m}") Duration messagesWindow,
        @Value("${upcx.rate-limits.reports.limit:5}") int reports,
        @Value("${upcx.rate-limits.reports.window:1h}") Duration reportsWindow,
        @Value("${upcx.rate-limits.support.limit:5}") int support,
        @Value("${upcx.rate-limits.support.window:1h}") Duration supportWindow,
        @Value("${upcx.rate-limits.evidence.limit:10}") int evidence,
        @Value("${upcx.rate-limits.evidence.window:10m}") Duration evidenceWindow,
        @Value("${upcx.rate-limits.images.limit:30}") int images,
        @Value("${upcx.rate-limits.images.window:10m}") Duration imagesWindow,
        @Value("${upcx.rate-limits.analytics.limit:120}") int analytics,
        @Value("${upcx.rate-limits.analytics.window:10m}") Duration analyticsWindow) {
        this(Clock.systemUTC(), Map.of(Category.MESSAGES, new Policy(messages, messagesWindow),
            Category.REPORTS, new Policy(reports, reportsWindow), Category.SUPPORT, new Policy(support, supportWindow),
            Category.EVIDENCE, new Policy(evidence, evidenceWindow), Category.IMAGES, new Policy(images, imagesWindow),
            Category.ANALYTICS, new Policy(analytics, analyticsWindow)));
    }

    public StudentRateLimiter(Clock clock, Map<Category, Policy> policies) {
        this.limiter = new FixedWindowRateLimiter(clock, 10_000);
        this.policies = Map.copyOf(policies);
    }

    public void require(UUID student, Category category) {
        var policy = policies.get(category);
        if (policy == null) return;
        var retryAfter = limiter.acquire(student + ":" + category.name(), policy.limit(), policy.window());
        if (retryAfter > 0) throw new RateLimitExceededException(retryAfter);
    }
}
