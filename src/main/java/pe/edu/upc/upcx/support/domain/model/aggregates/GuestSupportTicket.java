package pe.edu.upc.upcx.support.domain.model.aggregates;

import java.util.Locale;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A private visitor request. An email address does not establish an account identity. */
public record GuestSupportTicket(UUID id, String email, String subject, String body) {
    public static GuestSupportTicket create(String email, String subject, String body) {
        if (email == null || email.length() > 254 || !email.strip().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw DomainException.invalid("request.invalid_fields");
        }
        var content = SupportTicket.create(null, subject, body);
        return new GuestSupportTicket(content.id(), email.strip().toLowerCase(Locale.ROOT), content.subject(), content.body());
    }
}
