package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class AuthEfficiencyIntegrationTests {
    @Autowired AuthService auth;
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager transactions;
    @Autowired com.zaxxer.hikari.HikariDataSource pool;
    @MockitoSpyBean StudentRepository students;
    @MockitoBean OtpMailer mail;
    UUID student;
    String email;
    static final String PASSWORD = "Synthetic-efficiency-2026!";

    @AfterEach void clean() {
        if (email == null) return;
        db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
        db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
        db.sql("DELETE FROM students WHERE email=?").param(email).update();
    }

    void account(int cost) {
        student = UUID.randomUUID(); email = "perf-" + student + "@upc.edu.pe";
        db.sql("INSERT INTO students(id,email,name,password_hash,verified) VALUES (?,?,?, ?,true)")
            .params(student, email, "Cuenta sintética", new BCryptPasswordEncoder(cost).encode(PASSWORD)).update();
    }

    @Test void aLegacyPasswordIsRehashedOnlyAfterSuccessfulValidation() {
        account(12);
        assertThatThrownBy(() -> auth.login(email, "wrong")).hasMessageContaining("auth.credentials_invalid");
        assertThat(students.findById(student).orElseThrow().passwordHash()).startsWith("$2a$12$");
        assertThat(auth.current(auth.login(email, PASSWORD)).id()).isEqualTo(student);
        assertThat(students.findById(student).orElseThrow().passwordHash()).startsWith("$2a$10$");
    }

    @Test void aPasswordChangedAfterTheSnapshotCannotCreateAStaleSession() {
        account(10);
        doAnswer(call -> {
            @SuppressWarnings("unchecked") var snapshot = (java.util.Optional<Student>) call.callRealMethod();
            if (email.equals(call.getArgument(0))) students.updatePassword(student, new BCryptPasswordEncoder(10).encode("Replacement-password-2026!"));
            return snapshot;
        }).when(students).findByEmail(anyString());
        assertThatThrownBy(() -> auth.login(email, PASSWORD)).hasMessageContaining("auth.credentials_invalid");
        assertThat(db.sql("SELECT count(*) FROM sessions WHERE student_id=?").param(student).query(Integer.class).single()).isZero();
    }

    @Test void mailRunsAfterCommitAndDoesNotHoldTheStudentLock() {
        email = "perf-" + UUID.randomUUID() + "@upc.edu.pe";
        var received = new AtomicReference<UUID>();
        doAnswer(call -> {
            UUID challenge = call.getArgument(0);
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
            var separate = new TransactionTemplate(transactions);
            separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            separate.executeWithoutResult(status -> {
                // A different transaction sees the code and obtains the lock immediately.
                var id = db.sql("SELECT student_id FROM challenges WHERE id=?").param(challenge).query(UUID.class).single();
                db.sql("SELECT id FROM students WHERE id=? FOR UPDATE NOWAIT").param(id).query(UUID.class).single();
            });
            received.set(challenge);
            return null;
        }).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
        assertThat(auth.register(email, "Cuenta sintética", PASSWORD)).isEqualTo(received.get());
        assertThat(db.sql("SELECT secret_hash FROM challenges WHERE id=?").param(received.get()).query(String.class).single()).startsWith("$2a$06$");
    }

    @Test void aFailedMailLeavesNoCodeAndSpendsNoneOfTheLimit() {
        email = "perf-" + UUID.randomUUID() + "@upc.edu.pe";
        doThrow(new IllegalStateException("synthetic mail outage")).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
        assertThatThrownBy(() -> auth.register(email, "Cuenta sintética", PASSWORD)).hasMessageContaining("synthetic mail outage");
        assertThat(db.sql("SELECT count(*) FROM challenges c JOIN students s ON s.id=c.student_id WHERE s.email=?")
            .param(email).query(Integer.class).single()).isZero();
        // The one-minute wait and the daily limit only count codes that were really sent.
        doNothing().when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
        assertThat(auth.register(email, "Cuenta sintética", PASSWORD)).isNotNull();
    }
}
