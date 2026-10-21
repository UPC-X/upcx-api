package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class AuthConcurrencyIntegrationTests {
    private static final String PASSWORD = "Synthetic-test-password-2026!";
    private static final String NEW_PASSWORD = "Synthetic-replaced-password-2026!";
    @Autowired AuthService auth;
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean OtpMailer mail;
    private final Map<UUID, SentOtp> sent = new ConcurrentHashMap<>();
    private final List<String> emails = new ArrayList<>();
    private ExecutorService workers;
    private TransactionTemplate tx;

    record SentOtp(String recipient, String purpose, String code) {}
    record Account(UUID id, String email, UUID challengeId) {}

    @BeforeEach
    void captureSyntheticMail() {
        workers = Executors.newFixedThreadPool(2);
        tx = new TransactionTemplate(transactions);
        doAnswer(call -> {
            sent.put(call.getArgument(0), new SentOtp(call.getArgument(1),
                call.getArgument(2), call.getArgument(3)));
            return null;
        }).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
    }

    @AfterEach
    void cleanSyntheticAccounts() throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        for (var email : emails) {
            db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)")
                .param(email).update();
            db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)")
                .param(email).update();
            db.sql("DELETE FROM students WHERE email=?").param(email).update();
        }
    }

    @Test
    void rejectedOtpAttemptsCommitAndLockOutAfterFiveFailures() {
        var account = account(false);
        var code = sent.get(account.challengeId()).code();
        var wrong = code.equals("000000") ? "111111" : "000000";
        for (var attempt = 1; attempt <= 5; attempt++) {
            assertThatThrownBy(() -> auth.verify(account.challengeId(), wrong, ChallengePurpose.VERIFY, null))
                .isInstanceOf(DomainException.class);
            assertThat(db.sql("SELECT attempts FROM challenges WHERE id=?")
                .param(account.challengeId()).query(Integer.class).single()).isEqualTo(attempt);
        }
        assertThatThrownBy(() -> auth.verify(account.challengeId(), code, ChallengePurpose.VERIFY, null))
            .isInstanceOf(DomainException.class);
        assertThat(db.sql("SELECT verified FROM students WHERE id=?")
            .param(account.id()).query(Boolean.class).single()).isFalse();
    }

    @Test
    void failedDeliveryRollsBackRegistrationAndLeavesPreviousCodeUsableOnResend() {
        var account = account(false);
        makeResendEligible(account.id());
        doThrow(OtpMailer.unavailable()).when(mail)
            .send(any(UUID.class), anyString(), anyString(), anyString());

        assert503(() -> auth.request(account.email(), ChallengePurpose.VERIFY));
        assertThat(db.sql("SELECT count(*) FROM challenges WHERE student_id=?")
            .param(account.id()).query(Integer.class).single()).isEqualTo(1);
        assertThat(db.sql("SELECT used FROM challenges WHERE id=?")
            .param(account.challengeId()).query(Boolean.class).single()).isFalse();
        auth.verify(account.challengeId(), sent.get(account.challengeId()).code(), ChallengePurpose.VERIFY, null);

        var newEmail = newEmail();
        assert503(() -> auth.register(newEmail, "Estudiante sintético", PASSWORD));
        assertThat(db.sql("SELECT count(*) FROM students WHERE email=?")
            .param(newEmail).query(Integer.class).single()).isZero();
    }

    @Test
    void oldPasswordLoginCannotCreateASessionAfterConcurrentReset() throws Exception {
        var account = account(true);
        auth.login(account.email(), PASSWORD);
        makeResendEligible(account.id());
        var challenge = auth.request(account.email(), ChallengePurpose.RESET);
        var application = "synthetic-auth-" + UUID.randomUUID();
        var login = new ArrayList<Future<String>>();

        tx.executeWithoutResult(status -> {
            lockStudent(account.id());
            login.add(workers.submit(() -> tx.execute(inner -> {
                identifyConnection(application);
                return auth.login(account.email(), PASSWORD);
            })));
            waitForBlockedConnection(application);
            auth.verify(challenge, sent.get(challenge).code(), ChallengePurpose.RESET, NEW_PASSWORD);
        });

        assertThatThrownBy(() -> login.getFirst().get(15, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class)
            .hasCauseInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error.getCause()).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(db.sql("SELECT count(*) FROM sessions WHERE student_id=?")
            .param(account.id()).query(Integer.class).single()).isZero();
        assertThat(auth.login(account.email(), NEW_PASSWORD)).isNotBlank();
    }

    @Test
    void resendAndVerificationUseTheSameLockOrderWithoutDeadlock() throws Exception {
        raceResendWithVerification(ChallengePurpose.VERIFY);
    }

    @Test
    void resendAndPasswordResetUseTheSameLockOrderWithoutDeadlock() throws Exception {
        raceResendWithVerification(ChallengePurpose.RESET);
    }

    private void raceResendWithVerification(ChallengePurpose purpose) throws Exception {
        var account = account(purpose == ChallengePurpose.RESET);
        makeResendEligible(account.id());
        var oldChallenge = purpose == ChallengePurpose.VERIFY ? account.challengeId()
            : auth.request(account.email(), purpose);
        makeResendEligible(account.id());
        var application = "synthetic-auth-" + UUID.randomUUID();
        var verification = new ArrayList<Future<?>>();

        var replacement = tx.execute(status -> {
            lockStudent(account.id());
            verification.add(workers.submit(() -> tx.executeWithoutResult(inner -> {
                identifyConnection(application);
                auth.verify(oldChallenge, sent.get(oldChallenge).code(), purpose,
                    purpose == ChallengePurpose.RESET ? NEW_PASSWORD : null);
            })));
            waitForBlockedConnection(application);
            // The registrant resends with its own challenge, so the sign-up password carries over.
            return auth.request(account.email(), purpose, oldChallenge);
        });

        assertThatThrownBy(() -> verification.getFirst().get(15, TimeUnit.SECONDS))
            .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(DomainException.class);
        assertThat(db.sql("SELECT used FROM challenges WHERE id=?")
            .param(oldChallenge).query(Boolean.class).single()).isTrue();
        auth.verify(replacement, sent.get(replacement).code(), purpose,
            purpose == ChallengePurpose.RESET ? NEW_PASSWORD : null);
        assertThat(auth.login(account.email(), purpose == ChallengePurpose.RESET ? NEW_PASSWORD : PASSWORD)).isNotBlank();
    }

    private Account account(boolean verified) {
        var email = newEmail();
        var challenge = auth.register(email, "Estudiante sintético", PASSWORD);
        var id = db.sql("SELECT id FROM students WHERE email=?").param(email).query(UUID.class).single();
        if (verified) auth.verify(challenge, sent.get(challenge).code(), ChallengePurpose.VERIFY, null);
        return new Account(id, email, challenge);
    }

    private String newEmail() {
        var email = "synthetic-auth-" + UUID.randomUUID() + "@upc.edu.pe";
        emails.add(email);
        return email;
    }

    private void makeResendEligible(UUID student) {
        db.sql("UPDATE challenges SET created_at=now()-interval '2 minutes' WHERE student_id=?")
            .param(student).update();
    }

    private void lockStudent(UUID student) {
        db.sql("SELECT id FROM students WHERE id=? FOR UPDATE").param(student).query().singleRow();
    }

    private void identifyConnection(String application) {
        db.sql("SELECT set_config('application_name',?,true)").param(application).query().singleRow();
    }

    private void waitForBlockedConnection(String application) {
        var deadline = Instant.now().plusSeconds(10);
        while (Instant.now().isBefore(deadline)) {
            // PostgreSQL caches activity statistics until cleared within a transaction.
            db.sql("SELECT pg_stat_clear_snapshot()").query().singleRow();
            var blocked = db.sql("SELECT count(*) FROM pg_stat_activity WHERE application_name=? AND wait_event_type='Lock'")
                .param(application).query(Integer.class).single();
            if (blocked > 0) return;
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while coordinating the synthetic race", e);
            }
        }
        throw new AssertionError("Concurrent auth operation did not reach the held account lock");
    }

    private static void assert503(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
            error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
