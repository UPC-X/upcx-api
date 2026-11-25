package pe.edu.upc.upcx.analytics.interfaces.acl;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.analytics.application.internal.AnalyticsService;

/** What other contexts call once their change is stored. A failure here never fails their request. */
@Component
public class AnalyticsFacts {
    private final AnalyticsService analytics;

    public AnalyticsFacts(AnalyticsService analytics) { this.analytics = analytics; }

    public void listingPublished(HttpServletRequest req, UUID seller, UUID listing) { record(req, seller, "listing_published", listing); }

    public void messageCreated(HttpServletRequest req, UUID sender, UUID message) { record(req, sender, "conversation_message_created", message); }

    private void record(HttpServletRequest req, UUID student, String name, UUID subject) {
        try {
            analytics.fact(student, name, subject, req.getHeader("X-UPCX-Client"));
        } catch (RuntimeException ignored) {
            // Measurement is optional; the student's action already happened.
        }
    }
}
