package pe.edu.upc.upcx.communication.application.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.NotificationRepository;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.NotificationRepository.NotificationPage;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

@Service
public class NotificationService {
    private final NotificationRepository notifications;
    public NotificationService(NotificationRepository notifications) { this.notifications = notifications; }

    /** A failed activity rolls its notice back too. The actor already knows what they just did. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void receive(NotificationRequested event) {
        if (!event.recipientId().equals(event.actorId())) notifications.insert(event);
    }

    public NotificationPage list(UUID recipient, boolean unread, Pagination page) { return notifications.list(recipient, unread, page); }
    public Map<String,Object> summary(UUID recipient) { return notifications.summary(recipient); }
    @Transactional
    public void markRead(UUID recipient, List<UUID> ids) { notifications.markRead(recipient, ids); }
}
