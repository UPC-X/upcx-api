package pe.edu.upc.upcx.shared.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pe.edu.upc.upcx.shared.domain.exceptions.RateLimitExceededException;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Policy;

/** A controlled clock verifies reset and Retry-After without sleeps or changes to application time. */
class FixedWindowRateLimiterTest {
    @Test
    void windowsResetAtTheExactBoundaryAndRetryAfterRoundsUp() {
        var clock = new MutableClock();
        var limiter = new FixedWindowRateLimiter(clock, 10);
        assertThat(limiter.acquire("student:reports", 1, Duration.ofSeconds(60))).isZero();
        clock.advance(Duration.ofMillis(1001));
        assertThat(limiter.acquire("student:reports", 1, Duration.ofSeconds(60))).isEqualTo(59);
        clock.advance(Duration.ofMillis(58_999));
        assertThat(limiter.acquire("student:reports", 1, Duration.ofSeconds(60))).isZero();
    }

    @Test
    void capacityIsBoundedAndExpiredWindowsReleaseTheirSlots() {
        var clock = new MutableClock();
        var limiter = new FixedWindowRateLimiter(clock, 1);
        assertThat(limiter.acquire("first", 1, Duration.ofSeconds(1))).isZero();
        assertThat(limiter.acquire("second", 1, Duration.ofSeconds(1))).isEqualTo(1);
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.acquire("second", 1, Duration.ofSeconds(1))).isZero();
    }

    @Test
    void studentsAndCategoriesHaveIndependentBudgets() {
        var student = UUID.randomUUID();
        var limiter = new StudentRateLimiter(new MutableClock(), Map.of(Category.REPORTS, new Policy(1, Duration.ofHours(1)),
            Category.SUPPORT, new Policy(1, Duration.ofHours(1))));
        limiter.require(student, Category.REPORTS);
        assertThatThrownBy(() -> limiter.require(student, Category.REPORTS)).isInstanceOfSatisfying(RateLimitExceededException.class,
            error -> assertThat(error.retryAfterSeconds()).isEqualTo(3600));
        limiter.require(student, Category.SUPPORT);
        limiter.require(UUID.randomUUID(), Category.REPORTS);
    }

    @Test
    void concurrentRequestsCannotExceedTheBudget() throws Exception {
        var limiter = new FixedWindowRateLimiter(new MutableClock(), 10);
        var admitted = new AtomicInteger();
        var workers = Executors.newFixedThreadPool(4);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (var request = 0; request < 20; request++) futures.add(workers.submit(() -> {
                if (limiter.acquire("same-student:messages", 3, Duration.ofMinutes(1)) == 0) admitted.incrementAndGet();
            }));
            for (var result : futures) result.get(5, TimeUnit.SECONDS);
            assertThat(admitted.get()).isEqualTo(3);
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static class MutableClock extends Clock {
        private Instant current = Instant.parse("2026-10-21T12:00:00Z");
        void advance(Duration duration) { current = current.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return current; }
    }
}
