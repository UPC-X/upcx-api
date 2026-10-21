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
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A classmate signs up with someone else's UPC email; the mailbox owner must end up with the account. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class PendingSignupIntegrationTests {
    private static final String CLASSMATE_PASSWORD = "Synthetic-classmate-2026!";
    private static final String OWNER_PASSWORD = "Synthetic-owner-pass-2026!";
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
        var email = "pendiente-" + UUID.randomUUID() + "@upc.edu.pe";
        emails.add(email);
        return email;
    }

    /** The per-account limit is one code per minute; tests move earlier codes back in time. */
    void allowAnotherCode(String email) {
        db.sql("UPDATE challenges SET created_at=now()-interval '2 minutes' WHERE student_id=(SELECT id FROM students WHERE email=?)")
            .param(email).update();
    }

    String name(String email) {
        return db.sql("SELECT name FROM students WHERE email=?").param(email).query(String.class).single();
    }

    void assertLoginRejected(String email, String password) {
        assertThatThrownBy(() -> auth.login(email, password))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void ownerCanRegisterTheAccountAgainAndTheClassmateLosesIt() {
        var email = address();
        var classmate = auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD);
        allowAnotherCode(email);

        var owner = auth.register(email, "Dueña sintética", OWNER_PASSWORD);
        auth.verify(owner, codes.get(owner), ChallengePurpose.VERIFY, null);

        assertThat(auth.login(email, OWNER_PASSWORD)).isNotBlank();
        assertLoginRejected(email, CLASSMATE_PASSWORD);
        assertThat(name(email)).isEqualTo("Dueña sintética");
        assertThatThrownBy(() -> auth.verify(classmate, codes.get(classmate), ChallengePurpose.VERIFY, null))
            .isInstanceOf(DomainException.class);
    }

    @Test
    void verifyingThroughAResendDropsWhatTheClassmateTyped() {
        var email = address();
        auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD);
        allowAnotherCode(email);

        var resent = auth.request(email, ChallengePurpose.VERIFY);
        var student = auth.verify(resent, codes.get(resent), ChallengePurpose.VERIFY, null);

        assertThat(auth.hasPassword(student)).isFalse();
        assertLoginRejected(email, CLASSMATE_PASSWORD);
        assertThat(name(email)).isEqualTo(email.substring(0, email.indexOf('@')));
    }

    @Test
    void appLoginCodeOnAnAccountTheClassmateRegisteredDropsTheirPassword() {
        var email = address();
        auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD);
        allowAnotherCode(email);

        var challenge = auth.requestLoginCode(email);
        assertThat(auth.loginWithCode(challenge, codes.get(challenge))).isNotBlank();

        assertLoginRejected(email, CLASSMATE_PASSWORD);
    }

    @Test
    void passwordRecoveryVerifiesAnUnverifiedAccountForTheOwner() {
        var email = address();
        auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD);
        allowAnotherCode(email);

        var reset = auth.request(email, ChallengePurpose.RESET);
        auth.verify(reset, codes.get(reset), ChallengePurpose.RESET, OWNER_PASSWORD);

        assertThat(auth.login(email, OWNER_PASSWORD)).isNotBlank();
        assertLoginRejected(email, CLASSMATE_PASSWORD);
    }

    @Test
    void registrantKeepsTheirPasswordWhenResendingWithTheirOwnChallenge() {
        var email = address();
        var first = auth.register(email, "Estudiante sintético", OWNER_PASSWORD);
        allowAnotherCode(email);

        var resent = auth.request(email, ChallengePurpose.VERIFY, first);
        auth.verify(resent, codes.get(resent), ChallengePurpose.VERIFY, null);

        assertThat(auth.login(email, OWNER_PASSWORD)).isNotBlank();
        assertThat(name(email)).isEqualTo("Estudiante sintético");
    }

    @Test
    void aResendCannotBorrowTheSignupOfAnotherAccount() {
        var other = address();
        var otherChallenge = auth.register(other, "Otra cuenta", CLASSMATE_PASSWORD);
        var email = address();
        auth.register(email, "Estudiante sintético", OWNER_PASSWORD);
        allowAnotherCode(email);

        var resent = auth.request(email, ChallengePurpose.VERIFY, otherChallenge);
        auth.verify(resent, codes.get(resent), ChallengePurpose.VERIFY, null);

        assertLoginRejected(email, CLASSMATE_PASSWORD);
    }

    @Test
    void verifiedAccountsStillRejectANewRegistration() {
        var email = address();
        var challenge = auth.register(email, "Dueña sintética", OWNER_PASSWORD);
        auth.verify(challenge, codes.get(challenge), ChallengePurpose.VERIFY, null);
        allowAnotherCode(email);

        assertThatThrownBy(() -> auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD))
            .isInstanceOfSatisfying(DomainException.class,
                error -> assertThat(error.kind()).isEqualTo(DomainException.Kind.CONFLICT));
    }

    @Test
    void registeringAnUnverifiedAccountAgainStillWaitsAMinute() {
        var email = address();
        auth.register(email, "Compañero sintético", CLASSMATE_PASSWORD);

        assertThatThrownBy(() -> auth.register(email, "Dueña sintética", OWNER_PASSWORD))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }
}
