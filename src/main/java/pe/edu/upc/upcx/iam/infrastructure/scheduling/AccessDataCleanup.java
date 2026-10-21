package pe.edu.upc.upcx.iam.infrastructure.scheduling;

import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.ChallengeRepository;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.SessionRepository;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.MaintenanceTask;

/**
 * Removes ended sessions and codes that expired over a day ago. An expired sign-up code is kept that long because a
 * new code requested with it still carries the name and password chosen at registration.
 */
@Component
public class AccessDataCleanup implements MaintenanceTask {
    static final Duration CODE_RETENTION = Duration.ofDays(1);
    private final SessionRepository sessions;
    private final ChallengeRepository challenges;

    public AccessDataCleanup(SessionRepository sessions, ChallengeRepository challenges) {
        this.sessions = sessions; this.challenges = challenges;
    }

    @Override
    @Transactional
    public void run() {
        sessions.deleteExpired();
        challenges.deleteExpiredLongerThan(CODE_RETENTION);
    }
}
