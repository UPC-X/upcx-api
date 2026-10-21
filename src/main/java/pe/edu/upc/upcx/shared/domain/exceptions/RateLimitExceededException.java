package pe.edu.upc.upcx.shared.domain.exceptions;

/** A request budget was consumed; callers can retry after this many seconds. */
public class RateLimitExceededException extends RuntimeException {
    private final long retryAfterSeconds;
    public RateLimitExceededException(long retryAfterSeconds) {
        super("request.rate_limited");
        this.retryAfterSeconds = retryAfterSeconds;
    }
    public long retryAfterSeconds() { return retryAfterSeconds; }
}
