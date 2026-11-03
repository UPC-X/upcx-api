package pe.edu.upc.upcx.iam.application.internal;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;
import pe.edu.upc.upcx.iam.domain.model.entities.Challenge;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.CurrentTerms;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.InstitutionalEmail;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.Password;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.PendingSignup;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.SessionToken;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.ChallengeRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.SessionRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.TermsAcceptanceRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Sign-up, emailed codes, passwords and sessions. Every account operation locks the student before its challenges. */
@Service
public class AuthService {
    /** Every email is a decision: an account needs one code to prove its mailbox, and a few more only if something goes wrong. */
    static final int CODES_PER_DAY = 5;

    private final StudentRepository students;
    private final ChallengeRepository challenges;
    private final SessionRepository sessions;
    private final OtpMailer mail;
    private final TermsAcceptanceRepository terms;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(10);
    private final BCryptPasswordEncoder codes = new BCryptPasswordEncoder(6);
    // A literal avoids spending scarce startup CPU on a hash that never changes.
    private static final String DUMMY_HASH = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
    private final Semaphore hashing = new Semaphore(2, true);
    private final TransactionTemplate writing;
    private final TransactionTemplate invalidating;

    public AuthService(StudentRepository students, ChallengeRepository challenges, SessionRepository sessions, OtpMailer mail, TermsAcceptanceRepository terms, PlatformTransactionManager transactions) {
        this.students = students; this.challenges = challenges; this.sessions = sessions; this.mail = mail; this.terms = terms;
        writing = new TransactionTemplate(transactions);
        invalidating = new TransactionTemplate(transactions);
        invalidating.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UUID register(String address, String name, String password) { return register(address, name, password, null); }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UUID register(String address, String name, String password, String termsVersion) {
        var secret = new Password(password);
        var email = InstitutionalEmail.of(address);
        var pending = new PendingSignup(name.strip(), hash(() -> passwords.encode(secret.value())), termsVersion);
        return deliver(writing.execute(status -> register(email, pending)));
    }

    private PendingCode register(InstitutionalEmail email, PendingSignup pending) {
        // Lock also covers concurrent first registration for the same email.
        students.lockEmail(email.value());
        var existing = students.findByEmailForUpdate(email.value());
        if (existing.isPresent() && existing.get().verified()) throw DomainException.conflict("auth.account_exists");
        // Nobody owns an unverified account yet, so the mailbox owner can always register it again.
        if (existing.isPresent()) {
            throttle(existing.get().id());
            return send(existing.get().id(), email, ChallengePurpose.VERIFY, pending);
        }
        var id = UUID.randomUUID();
        students.insertUnverified(id, email.value(), email.provisionalName());
        return send(id, email, ChallengePurpose.VERIFY, pending);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UUID request(String address, ChallengePurpose purpose) {
        return request(address, purpose, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UUID request(String address, ChallengePurpose purpose, UUID previous) {
        return deliver(writing.execute(status -> prepareRequest(address, purpose, previous)));
    }

    private PendingCode prepareRequest(String address, ChallengePurpose purpose, UUID previous) {
        var email = InstitutionalEmail.of(address);
        var student = students.findByEmailForUpdate(email.value());
        // Unknown and already verified addresses get a decoy challenge, so the reply reveals no account.
        if (student.isEmpty() || (purpose == ChallengePurpose.VERIFY && student.get().verified())) return new PendingCode(UUID.randomUUID(), null, null, null, null);
        throttle(student.get().id());
        // Only the client that holds the sign-up challenge can carry its name and password to a new code.
        var pending = previous == null || purpose != ChallengePurpose.VERIFY ? null
            : challenges.findPendingSignup(previous, student.get().id()).orElse(null);
        return send(student.get().id(), email, purpose, pending);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UUID requestDeletionCode(UUID id) {
        return deliver(writing.execute(status -> prepareDeletionCode(id)));
    }

    private PendingCode prepareDeletionCode(UUID id) {
        students.lock(id);
        var student = students.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required"));
        throttle(id);
        return send(id, InstitutionalEmail.of(student.email()), ChallengePurpose.DELETE, null);
    }

    void throttle(UUID student) {
        if (challenges.countLastMinute(student) > 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "auth.code_wait");
        if (challenges.countLastDay(student) >= CODES_PER_DAY) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "auth.code_daily_limit");
    }

    PendingCode send(UUID student, InstitutionalEmail email, ChallengePurpose purpose, PendingSignup pending) {
        students.lock(student);
        var code = String.format("%06d", random.nextInt(1_000_000));
        var challenge = Challenge.issue(student, purpose, hash(() -> codes.encode(code)), pending, Instant.now());
        challenges.invalidate(student, purpose);
        challenges.insert(challenge);
        return new PendingCode(challenge.id(), student, email.value(), purpose.value(), code);
    }

    private record PendingCode(UUID id, UUID student, String email, String purpose, String code) {}

    private UUID deliver(PendingCode pending) {
        if (pending.student() == null) return pending.id();
        // execute() has returned and released both the lock and the JDBC connection before network I/O.
        try { mail.send(pending.id(), pending.email(), pending.purpose(), pending.code()); }
        catch (RuntimeException failure) {
            try {
                invalidating.executeWithoutResult(status -> {
                    students.lock(pending.student());
                    challenges.delete(pending.id());
                });
            } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        return pending.id();
    }

    // Failed attempts must commit; do not roll back this transaction for rejected codes.
    @Transactional(noRollbackFor = {DomainException.class, ResponseStatusException.class})
    public UUID verify(UUID id, String code, ChallengePurpose purpose, String newPassword) {
        var password = purpose == ChallengePurpose.RESET ? new Password(newPassword) : null;
        var student = challenges.findStudentId(id, purpose).orElseThrow(() -> DomainException.invalid("auth.code_invalid"));
        students.lock(student);
        var challenge = challenges.findForUpdate(id, purpose).orElseThrow(() -> DomainException.invalid("auth.code_invalid"));
        if (!challenge.isOpen(Instant.now())) throw DomainException.invalid("auth.code_expired");
        var matched = challenge.attempt(code, (value, encoded) -> hash(() -> codes.matches(value, encoded)));
        challenges.saveAttempt(challenge);
        if (!matched) throw DomainException.invalid("auth.code_invalid");
        var verified = students.isVerified(challenge.studentId());
        if (password != null) {
            students.updatePassword(challenge.studentId(), hash(() -> passwords.encode(password.value())));
            sessions.deleteAllFor(challenge.studentId());
        }
        if (!verified) claim(challenge);
        return challenge.studentId();
    }

    // First proof of the mailbox: decide what survives from the sign-up, then void every code requested before it.
    void claim(Challenge challenge) {
        switch (challenge.claim()) {
            case APPLY_SIGNUP -> {
                students.verifyWithSignup(challenge.studentId(), challenge.pending());
                // An outdated client showed other terms, so its owner still has to accept the current ones.
                if (CurrentTerms.is(challenge.pending().pendingTermsVersion())) terms.accept(challenge.studentId(), CurrentTerms.VERSION);
            }
            case KEEP_NEW_PASSWORD -> students.verifyKeepingPassword(challenge.studentId());
            case DISCARD_SIGNUP -> students.verifyWithoutPassword(challenge.studentId());
        }
        challenges.invalidateOpen(challenge.studentId());
    }

    public boolean hasPassword(UUID student) { return students.hasPassword(student); }

    public String login(String address, String password) { return login(address, password, false); }

    /** A renewable session stays open while it keeps being used, so returning to the app never costs an email. */
    public String login(String address, String password, boolean renewable) {
        var email = InstitutionalEmail.of(address).value();
        for (int attempt = 0; attempt < 2; attempt++) {
            var token = loginAttempt(email, password, renewable);
            if (token != null) return token;
        }
        throw invalidCredentials();
    }

    private String loginAttempt(String email, String password, boolean renewable) {
        var snapshot = students.findByEmail(email).orElse(null);
        var encoded = snapshot == null || snapshot.passwordHash() == null ? DUMMY_HASH : snapshot.passwordHash();
        var replacement = hash(() -> {
            if (!passwords.matches(password, encoded) || snapshot == null || !snapshot.verified() || !snapshot.hasPassword())
                throw invalidCredentials();
            // upgradeEncoding only detects lower costs; explicitly replace older cost-12 hashes too.
            return encoded.startsWith("$2a$10$") || encoded.startsWith("$2b$10$") ? encoded : passwords.encode(password);
        });
        return writing.execute(status -> {
            var current = students.findByEmailForUpdate(email).orElseThrow(AuthService::invalidCredentials);
            // Reset/deletion can win while BCrypt runs. Never mint a session from the stale password.
            if (!current.id().equals(snapshot.id()) || !current.verified()) throw invalidCredentials();
            // Another login may have rehashed the same password. Re-read and re-verify outside the lock once.
            if (!Objects.equals(current.passwordHash(), encoded)) return null;
            if (!replacement.equals(encoded)) students.updatePassword(current.id(), replacement);
            return renewable ? createRenewableSession(current.id()) : createSession(current.id());
        });
    }

    private static ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.credentials_invalid");
    }

    private <T> T hash(Supplier<T> operation) {
        hashing.acquireUninterruptibly();
        try { return operation.get(); }
        finally { hashing.release(); }
    }

    public String createSession(UUID studentId) {
        var token = SessionToken.generate(random);
        sessions.insert(token.digest(), studentId);
        return token.value();
    }

    public String createRenewableSession(UUID studentId) {
        var token = SessionToken.generate(random);
        sessions.insertRenewable(token.digest(), studentId);
        return token.value();
    }

    public Student current(String token) {
        return sessions.findVerifiedStudent(new SessionToken(token).digest())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required"));
    }

    public void logout(String token) { sessions.delete(new SessionToken(token).digest()); }
}
