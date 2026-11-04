package pe.edu.upc.upcx.communication.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.NotificationRepository;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.StudentBlockRepository;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;

/** Notices and blocks have no use once the account is gone. Messages stay: they are also the other person's record. */
@Component
public class CommunicationAccountClosure implements AccountClosure {
    private final NotificationRepository notifications;
    private final StudentBlockRepository blocks;

    public CommunicationAccountClosure(NotificationRepository notifications, StudentBlockRepository blocks) {
        this.notifications = notifications; this.blocks = blocks;
    }

    @Override public void close(UUID student) {
        notifications.deleteAllFor(student);
        blocks.removeAllOf(student);
    }
}
