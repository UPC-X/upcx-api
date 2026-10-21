package pe.edu.upc.upcx.shared.infrastructure.security;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** Bounded in-memory request windows shared by the account and authenticated-student guards. */
public final class FixedWindowRateLimiter {
    private record Bucket(long started, long windowMillis, int used) {}
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final Clock clock;
    private final int capacity;

    public FixedWindowRateLimiter(Clock clock, int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("The bucket capacity must be positive");
        this.clock = clock;
        this.capacity = capacity;
    }

    /** Zero means admitted; otherwise the returned seconds are suitable for the HTTP Retry-After header. */
    public synchronized long acquire(String key, int limit, Duration window) {
        var millis = window.toMillis();
        if (limit < 1 || millis < 1) throw new IllegalArgumentException("The request limit and window must be positive");
        var now = clock.millis();
        buckets.entrySet().removeIf(entry -> now - entry.getValue().started() >= entry.getValue().windowMillis());
        var bucket = buckets.get(key);
        if (bucket == null) {
            if (buckets.size() >= capacity) return seconds(millis);
            buckets.put(key, new Bucket(now, millis, 1));
            return 0;
        }
        if (bucket.used() >= limit) return seconds(Math.max(1, bucket.windowMillis() - (now - bucket.started())));
        buckets.put(key, new Bucket(bucket.started(), bucket.windowMillis(), bucket.used() + 1));
        return 0;
    }

    private static long seconds(long millis) { return Math.max(1, (millis + 999) / 1000); }
}
