package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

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
import pe.edu.upc.upcx.iam.domain.model.valueobjects.SessionToken;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class AccessCodeIntegrationTests {
    private static final String PASSWORD = "Synthetic-test-password-2026!";
    @Autowired AuthService auth;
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

    @Test
    void firstCodeCreatesAnUnverifiedAccountAndTheCodeOpensASession() {
        var email = address();
        var challenge = auth.requestLoginCode(email);
        assertThat(db.sql("SELECT verified FROM students WHERE email=?").param(email).query(Boolean.class).single()).isFalse();

        var token = auth.loginWithCode(challenge, codes.get(challenge));

        assertThat(db.sql("SELECT verified FROM students WHERE email=?").param(email).query(Boolean.class).single()).isTrue();
        assertThat(db.sql("SELECT password_hash IS NULL FROM students WHERE email=?").param(email).query(Boolean.class).single()).isTrue();
        assertThat(db.sql("SELECT count(*) FROM sessions WHERE token_hash=?").param(new SessionToken(token).digest()).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void secondCodeWithinAMinuteIsRejectedForTheSameAccount() {
        var email = address();
        auth.requestLoginCode(email);
        assertThatThrownBy(() -> auth.requestLoginCode(email))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    @Test
    void wrongCodesLockTheChallengeEvenWithTheRightCodeAfterward() {
        var email = address();
        var challenge = auth.requestLoginCode(email);
        var code = codes.get(challenge);
        var wrong = code.equals("000000") ? "111111" : "000000";
        for (var attempt = 1; attempt <= 5; attempt++) {
            assertThatThrownBy(() -> auth.loginWithCode(challenge, wrong)).isInstanceOf(DomainException.class);
        }
        assertThatThrownBy(() -> auth.loginWithCode(challenge, code)).isInstanceOf(DomainException.class);
        assertThat(db.sql("SELECT count(*) FROM sessions s JOIN students st ON st.id=s.student_id WHERE st.email=?")
            .param(email).query(Long.class).single()).isZero();
    }

    @Test
    void loginCodesCannotVerifyTheSignupPurpose() {
        var email = address();
        var challenge = auth.requestLoginCode(email);
        var code = codes.get(challenge);
        assertThatThrownBy(() -> auth.verify(challenge, code, ChallengePurpose.VERIFY, null)).isInstanceOf(DomainException.class);
    }

    @Test
    void accountCreatedByCodeHasNoPasswordToLogInWith() {
        var email = address();
        var challenge = auth.requestLoginCode(email);
        auth.loginWithCode(challenge, codes.get(challenge));
        assertThatThrownBy(() -> auth.login(email, PASSWORD)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void registeredAccountStillGetsAtMostOneCodePerMinute() {
        var email = address();
        auth.register(email, "Cuenta Sintética", PASSWORD);
        assertThatThrownBy(() -> auth.requestLoginCode(email))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }
}
