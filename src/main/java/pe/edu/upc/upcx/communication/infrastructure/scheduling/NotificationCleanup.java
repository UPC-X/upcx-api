package pe.edu.upc.upcx.communication.infrastructure.scheduling;

import java.time.Duration;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.NotificationRepository;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.MaintenanceTask;

/** Notifications read more than ninety days ago leave the inbox; unread ones stay until their recipient reads them. */
@Component
public class NotificationCleanup implements MaintenanceTask {
    static final Duration READ_RETENTION = Duration.ofDays(90);
    private final NotificationRepository notifications;

    public NotificationCleanup(NotificationRepository notifications) { this.notifications = notifications; }

    @Override
    public void run() { notifications.deleteReadLongerThan(READ_RETENTION); }
}
