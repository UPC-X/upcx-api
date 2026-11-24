package pe.edu.upc.upcx.analytics.application.internal;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;

/**
 * Agreements, completions and receipts count once they are stored. Both participants of an agreement or a completion
 * get the fact; a receipt counts for its author.
 */
@Component
public class DealFactsListener {
    private final AnalyticsService analytics;

    public DealFactsListener(AnalyticsService analytics) { this.analytics = analytics; }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(NotificationRequested event) {
        if (event.actorId() == null || event.dealId() == null) return;
        try {
            switch (event.kind()) {
                case "deal_agreed" -> both(event, "deal_accepted");
                case "deal_completed" -> both(event, "deal_completed");
                case "payment_evidence_sent" -> analytics.fact(event.actorId(), "payment_evidence_created", event.dealId(), null);
                default -> {}
            }
        } catch (RuntimeException ignored) {
            // Measurement is optional; the deal already changed.
        }
    }

    private void both(NotificationRequested event, String name) {
        analytics.fact(event.actorId(), name, event.dealId(), null);
        analytics.fact(event.recipientId(), name, event.dealId(), null);
    }
}
