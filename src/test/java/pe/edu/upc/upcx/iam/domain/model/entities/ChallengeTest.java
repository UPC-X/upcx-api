package pe.edu.upc.upcx.iam.domain.model.entities;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.PendingSignup;

class ChallengeTest {
    private static final Instant NOW = Instant.parse("2026-10-20T15:00:00Z");

    private static Challenge issue(ChallengePurpose purpose, PendingSignup pending) {
        return Challenge.issue(UUID.randomUUID(), purpose, "hash-of-123456", pending, NOW);
    }

    private static boolean matches(String code, String hash) { return hash.equals("hash-of-" + code); }

    @Test
    void aCodeStaysOpenForTenMinutes() {
        var challenge = issue(ChallengePurpose.DELETE, null);
        assertThat(challenge.isOpen(NOW)).isTrue();
        assertThat(challenge.isOpen(NOW.plus(Duration.ofMinutes(10)))).isTrue();
        assertThat(challenge.isOpen(NOW.plus(Duration.ofMinutes(10)).plusSeconds(1))).isFalse();
    }

    @Test
    void fiveWrongAttemptsCloseTheCodeEvenForTheRightOne() {
        var challenge = issue(ChallengePurpose.DELETE, null);
        for (int attempt = 1; attempt <= Challenge.MAX_ATTEMPTS; attempt++) {
            assertThat(challenge.attempt("000000", ChallengeTest::matches)).isFalse();
            assertThat(challenge.attempts()).isEqualTo(attempt);
        }
        assertThat(challenge.isOpen(NOW)).isFalse();
    }

    @Test
    void theFirstMatchSpendsTheCode() {
        var challenge = issue(ChallengePurpose.VERIFY, null);
        assertThat(challenge.attempt("123456", ChallengeTest::matches)).isTrue();
        assertThat(challenge.used()).isTrue();
        assertThat(challenge.isOpen(NOW)).isFalse();
    }

    @Test
    void onlyTheSignupsOwnCodeKeepsWhatItTyped() {
        var pending = new PendingSignup("Estudiante sintético", "synthetic-hash", null);
        assertThat(issue(ChallengePurpose.VERIFY, pending).claim()).isEqualTo(Challenge.Claim.APPLY_SIGNUP);
        assertThat(issue(ChallengePurpose.VERIFY, null).claim()).isEqualTo(Challenge.Claim.DISCARD_SIGNUP);
        assertThat(issue(ChallengePurpose.DELETE, null).claim()).isEqualTo(Challenge.Claim.DISCARD_SIGNUP);
        assertThat(issue(ChallengePurpose.RESET, null).claim()).isEqualTo(Challenge.Claim.KEEP_NEW_PASSWORD);
        assertThat(pending.toString()).doesNotContain("synthetic-hash");
    }
}
