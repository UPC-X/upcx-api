package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class AccessCodeIntegrationTests {
    private static final String PASSWORD = "Synthetic-test-password-2026!";
    @Autowired AuthService auth;
    @Autowired StudentRepository students;
    @Autowired JdbcClient db;
    @MockitoBean OtpMailer mail;
    private final Map<UUID, String> codes = new ConcurrentHashMap<>();
    private final List<String> emails = new ArrayList<>();

    @BeforeEach
    void captureSyntheticCodes() {
        doAnswer(call -> {
            codes.put(call.getArgument(0), call.getArgument(3));
            return null;
        }).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
    }

    @AfterEach
    void cleanSyntheticAccounts() {
        for (var email : emails) {
            db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM students WHERE email=?").param(email).update();
        }
        emails.clear();
    }

    String address() {
        var email = "acceso-" + UUID.randomUUID() + "@upc.edu.pe";
        emails.add(email);
        return email;
    }

    boolean verified(String email) {
        return db.sql("SELECT verified FROM students WHERE email=?").param(email).query(Boolean.class).single();
    }

    /** The per-account limit is one code per minute; tests move earlier codes back in time. */
    void allowAnotherCode(String email) {
        db.sql("UPDATE challenges SET created_at=created_at - interval '2 minutes' WHERE student_id=(SELECT id FROM students WHERE email=?)")
            .param(email).update();
    }

    @Test
    void anAccountStaysUnverifiedUntilItsOnlyCodeProvesTheMailbox() {
        var email = address();
        var challenge = auth.register(email, "Cuenta Sintética", PASSWORD);
        assertThat(verified(email)).isFalse();
        assertThatThrownBy(() -> auth.login(email, PASSWORD)).isInstanceOf(ResponseStatusException.class);

        auth.verify(challenge, codes.get(challenge), ChallengePurpose.VERIFY, null);

        assertThat(verified(email)).isTrue();
        assertThat(auth.login(email, PASSWORD)).isNotBlank();
        verify(mail, times(1)).send(any(UUID.class), anyString(), anyString(), anyString());
    }

    @Test
    void enteringAgainSendsNoEmail() {
        var email = address();
        var challenge = auth.register(email, "Cuenta Sintética", PASSWORD);
        auth.verify(challenge, codes.get(challenge), ChallengePurpose.VERIFY, null);
        clearInvocations(mail);

        auth.login(email, PASSWORD);
        auth.login(email, PASSWORD, true);

        verify(mail, never()).send(any(UUID.class), anyString(), anyString(), anyString());
    }

    @Test
    void secondCodeWithinAMinuteIsRejectedForTheSameAccount() {
        var email = address();
        auth.register(email, "Cuenta Sintética", PASSWORD);
        assertThatThrownBy(() -> auth.request(email, ChallengePurpose.RESET))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                assertThat(error.getReason()).isEqualTo("auth.code_wait");
            });
    }

    @Test
    void anAccountGetsAtMostFiveCodesADay() {
        var email = address();
        auth.register(email, "Cuenta Sintética", PASSWORD);
        for (var code = 2; code <= 5; code++) {
            allowAnotherCode(email);
            auth.request(email, ChallengePurpose.RESET);
        }
        allowAnotherCode(email);
        assertThatThrownBy(() -> auth.request(email, ChallengePurpose.RESET))
            .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                assertThat(error.getReason()).isEqualTo("auth.code_daily_limit");
            });
        verify(mail, times(5)).send(any(UUID.class), anyString(), anyString(), anyString());

        db.sql("UPDATE challenges SET created_at=now() - interval '25 hours' WHERE student_id=(SELECT id FROM students WHERE email=?)")
            .param(email).update();
        assertThat(auth.request(email, ChallengePurpose.RESET)).isNotNull();
    }

    @Test
    void wrongCodesLockTheChallengeEvenWithTheRightCodeAfterward() {
        var email = address();
        var challenge = auth.register(email, "Cuenta Sintética", PASSWORD);
        var code = codes.get(challenge);
        var wrong = code.equals("000000") ? "111111" : "000000";
        for (var attempt = 1; attempt <= 5; attempt++) {
            assertThatThrownBy(() -> auth.verify(challenge, wrong, ChallengePurpose.VERIFY, null)).isInstanceOf(DomainException.class);
        }
        assertThatThrownBy(() -> auth.verify(challenge, code, ChallengePurpose.VERIFY, null)).isInstanceOf(DomainException.class);
        assertThat(verified(email)).isFalse();
    }

    @Test
    void aRecoveryCodeCannotVerifyASignup() {
        var email = address();
        auth.register(email, "Cuenta Sintética", PASSWORD);
        allowAnotherCode(email);
        var challenge = auth.request(email, ChallengePurpose.RESET);
        var code = codes.get(challenge);
        assertThatThrownBy(() -> auth.verify(challenge, code, ChallengePurpose.VERIFY, null)).isInstanceOf(DomainException.class);
    }

    @Test
    void anAccountFromTheFormerCodeAccessCreatesItsPasswordThroughRecovery() {
        var email = address();
        var id = UUID.randomUUID();
        students.insertUnverified(id, email, "Cuenta Sintética");
        students.verifyWithoutPassword(id);
        assertThatThrownBy(() -> auth.login(email, PASSWORD)).isInstanceOf(ResponseStatusException.class);

        var reset = auth.request(email, ChallengePurpose.RESET);
        auth.verify(reset, codes.get(reset), ChallengePurpose.RESET, PASSWORD);

        assertThat(auth.login(email, PASSWORD, true)).isNotBlank();
    }
}
