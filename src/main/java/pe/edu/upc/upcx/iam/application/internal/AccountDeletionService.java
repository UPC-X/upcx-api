package pe.edu.upc.upcx.iam.application.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.ChallengeRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.SessionRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Closing an account cannot be undone, so a session alone is not enough: it takes a code sent to the mailbox. The row
 * stays without anything that identifies the student, so closed deals, messages and reviews stay whole for the other person.
 */
@Service
public class AccountDeletionService {
    private final AuthService auth;
    private final StudentRepository students;
    private final ChallengeRepository challenges;
    private final SessionRepository sessions;
    private final List<AccountClosure> closures;
    private final TransactionTemplate closing;

    public AccountDeletionService(AuthService auth, StudentRepository students, ChallengeRepository challenges, SessionRepository sessions,
                                  List<AccountClosure> closures, PlatformTransactionManager transactions) {
        this.auth = auth; this.students = students; this.challenges = challenges; this.sessions = sessions; this.closures = closures;
        this.closing = new TransactionTemplate(transactions);
    }

    /** Refused before sending anything while the account cannot be closed, so no code is spent on a dead end. */
    public UUID requestCode(UUID student) {
        requireClosable(student);
        return auth.requestDeletionCode(student);
    }

    // Two transactions on purpose: a code spent on a wrong guess or on a refused closing stays spent.
    public void delete(UUID student, UUID challengeId, String code) {
        requireClosable(student);
        if (challenges.findStudentId(challengeId, ChallengePurpose.DELETE).filter(student::equals).isEmpty()) throw DomainException.invalid("auth.code_invalid");
        auth.verify(challengeId, code, ChallengePurpose.DELETE, null);
        closing.executeWithoutResult(status -> close(student));
    }

    // The second check runs after the listings are locked, so it sees any deal opened on them before the locks were
    // taken. A counterpart's new proposal in a chat on someone else's listing can still slip past it: nothing is
    // reserved until both accept, the accept answers contact.closed, and the counterpart can cancel it.
    private void close(UUID student) {
        closures.forEach(closure -> closure.close(student));
        requireClosable(student);
        students.lock(student);
        sessions.deleteAllFor(student);
        challenges.deleteAllFor(student);
        students.anonymize(student, UUID.randomUUID());
    }

    private void requireClosable(UUID student) { closures.forEach(closure -> closure.requireClosable(student)); }
}
