package pe.edu.upc.upcx.iam.domain.model.entities;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BiPredicate;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.PendingSignup;

/** A six-digit code emailed to a student: valid for ten minutes and five attempts, and spent by its first match. */
public class Challenge {
    public static final Duration LIFETIME = Duration.ofMinutes(10);
    public static final int MAX_ATTEMPTS = 5;

    /** What the first proof of an unverified mailbox keeps from the sign-up that created the account. */
    public enum Claim { APPLY_SIGNUP, KEEP_NEW_PASSWORD, DISCARD_SIGNUP }

    private final UUID id;
    private final UUID studentId;
    private final ChallengePurpose purpose;
    private final String secretHash;
    private final Instant expiresAt;
    private int attempts;
    private boolean used;
    private final PendingSignup pending;

    public Challenge(UUID id, UUID studentId, ChallengePurpose purpose, String secretHash, Instant expiresAt,
                     int attempts, boolean used, PendingSignup pending) {
        this.id = id; this.studentId = studentId; this.purpose = purpose; this.secretHash = secretHash;
        this.expiresAt = expiresAt; this.attempts = attempts; this.used = used; this.pending = pending;
    }

    public static Challenge issue(UUID studentId, ChallengePurpose purpose, String secretHash, PendingSignup pending, Instant now) {
        return new Challenge(UUID.randomUUID(), studentId, purpose, secretHash, now.plus(LIFETIME), 0, false, pending);
    }

    public boolean isOpen(Instant now) { return !used && attempts < MAX_ATTEMPTS && !expiresAt.isBefore(now); }

    /** Spends one attempt. The caller stores it even when the code is wrong, or guesses would be free. */
    public boolean attempt(String code, BiPredicate<String,String> matches) {
        attempts++;
        if (!matches.test(code, secretHash)) return false;
        used = true;
        return true;
    }

    /**
     * Whatever an unverified sign-up typed survives only if this is its own challenge; otherwise someone else
     * may have typed it, so the owner starts clean. A reset keeps the password the owner has just chosen.
     */
    public Claim claim() {
        if (purpose == ChallengePurpose.VERIFY && pending != null) return Claim.APPLY_SIGNUP;
        if (purpose == ChallengePurpose.RESET) return Claim.KEEP_NEW_PASSWORD;
        return Claim.DISCARD_SIGNUP;
    }

    public UUID id() { return id; }
    public UUID studentId() { return studentId; }
    public ChallengePurpose purpose() { return purpose; }
    public String secretHash() { return secretHash; }
    public Instant expiresAt() { return expiresAt; }
    public int attempts() { return attempts; }
    public boolean used() { return used; }
    public PendingSignup pending() { return pending; }
}
