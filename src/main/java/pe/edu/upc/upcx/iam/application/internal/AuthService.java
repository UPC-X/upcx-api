package pe.edu.upc.upcx.iam.application.internal;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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
    private final StudentRepository students;
    private final ChallengeRepository challenges;
    private final SessionRepository sessions;
    private final OtpMailer mail;
    private final TermsAcceptanceRepository terms;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyHash = passwords.encode("invalid-account-timing-pad");

    public AuthService(StudentRepository students, ChallengeRepository challenges, SessionRepository sessions, OtpMailer mail, TermsAcceptanceRepository terms) {
        this.students = students; this.challenges = challenges; this.sessions = sessions; this.mail = mail; this.terms = terms;
    }

    @Transactional
    public UUID register(String address, String name, String password) { return register(address, name, password, null); }

    @Transactional
    public UUID register(String address, String name, String password, String termsVersion) {
        var secret = new Password(password);
        var email = InstitutionalEmail.of(address);
        // Lock also covers concurrent first registration for the same email.
        students.lockEmail(email.value());
        var existing = students.findByEmailForUpdate(email.value());
        if (existing.isPresent() && existing.get().verified()) throw DomainException.conflict("auth.account_exists");
        // Nobody owns an unverified account yet, so the mailbox owner can always register it again.
        var pending = new PendingSignup(name.strip(), passwords.encode(secret.value()), termsVersion);
        if (existing.isPresent()) {
            throttle(existing.get().id());
            return send(existing.get().id(), email, ChallengePurpose.VERIFY, pending);
        }
        var id = UUID.randomUUID();
        students.insertUnverified(id, email.value(), email.provisionalName());
        return send(id, email, ChallengePurpose.VERIFY, pending);
    }

    @Transactional
    public UUID request(String address, ChallengePurpose purpose) {
        return request(address, purpose, null);
    }

    @Transactional
    public UUID request(String address, ChallengePurpose purpose, UUID previous) {
        var email = InstitutionalEmail.of(address);
        var student = students.findByEmailForUpdate(email.value());
        // Unknown and already verified addresses get a decoy challenge, so the reply reveals no account.
        if (student.isEmpty() || (purpose == ChallengePurpose.VERIFY && student.get().verified())) return UUID.randomUUID();
        throttle(student.get().id());
        // Only the client that holds the sign-up challenge can carry its name and password to a new code.
        var pending = previous == null || purpose != ChallengePurpose.VERIFY ? null
            : challenges.findPendingSignup(previous, student.get().id()).orElse(null);
        return send(student.get().id(), email, purpose, pending);
    }

    @Transactional
    public UUID requestLoginCode(String address) {
        var email = InstitutionalEmail.of(address);
        // Same lock as registration: concurrent first requests for one email must not both insert the account.
        students.lockEmail(email.value());
        var student = students.findByEmailForUpdate(email.value());
        if (student.isEmpty()) {
            var id = UUID.randomUUID();
            students.insertUnverified(id, email.value(), email.provisionalName());
            return send(id, email, ChallengePurpose.LOGIN, null);
        }
        throttle(student.get().id());
        return send(student.get().id(), email, ChallengePurpose.LOGIN, null);
    }

    @Transactional
    public UUID requestDeletionCode(UUID id) {
        var student = students.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required"));
        throttle(id);
        return send(id, InstitutionalEmail.of(student.email()), ChallengePurpose.DELETE, null);
    }

    void throttle(UUID student) {
        if (challenges.countLastMinute(student) > 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "auth.code_wait");
    }

    UUID send(UUID student, InstitutionalEmail email, ChallengePurpose purpose, PendingSignup pending) {
        students.lock(student);
        var code = String.format("%06d", random.nextInt(1_000_000));
        var challenge = Challenge.issue(student, purpose, passwords.encode(code), pending, Instant.now());
        challenges.invalidate(student, purpose);
        challenges.insert(challenge);
        mail.send(challenge.id(), email.value(), purpose.value(), code);
        return challenge.id();
    }

    // Failed attempts must commit; do not roll back this transaction for rejected codes.
    @Transactional(noRollbackFor = {DomainException.class, ResponseStatusException.class})
    public UUID verify(UUID id, String code, ChallengePurpose purpose, String newPassword) {
        var password = purpose == ChallengePurpose.RESET ? new Password(newPassword) : null;
        var student = challenges.findStudentId(id, purpose).orElseThrow(() -> DomainException.invalid("auth.code_invalid"));
        students.lock(student);
        var challenge = challenges.findForUpdate(id, purpose).orElseThrow(() -> DomainException.invalid("auth.code_invalid"));
        if (!challenge.isOpen(Instant.now())) throw DomainException.invalid("auth.code_expired");
        var matched = challenge.attempt(code, passwords::matches);
        challenges.saveAttempt(challenge);
        if (!matched) throw DomainException.invalid("auth.code_invalid");
        var verified = students.isVerified(challenge.studentId());
        if (password != null) {
            students.updatePassword(challenge.studentId(), passwords.encode(password.value()));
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

    // Possessing the emailed code proves ownership; verification and the session commit together.
    @Transactional(noRollbackFor = {DomainException.class, ResponseStatusException.class})
    public String loginWithCode(UUID id, String code) {
        return createSession(verify(id, code, ChallengePurpose.LOGIN, null));
    }

    @Transactional
    public String login(String address, String password) {
        // Serialize password validation and session creation with password resets.
        var student = students.findByEmailForUpdate(InstitutionalEmail.of(address).value());
        var matches = passwords.matches(password, student.map(Student::passwordHash).orElse(dummyHash));
        if (!matches || student.isEmpty() || !student.get().verified()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.credentials_invalid");
        return createSession(student.get().id());
    }

    public String createSession(UUID studentId) {
        var token = SessionToken.generate(random);
        sessions.insert(token.digest(), studentId);
        return token.value();
    }

    public Student current(String token) {
        return sessions.findVerifiedStudent(new SessionToken(token).digest())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required"));
    }

    public void logout(String token) { sessions.delete(new SessionToken(token).digest()); }
}
