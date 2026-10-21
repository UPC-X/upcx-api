package pe.edu.upc.upcx.support.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A private, authenticated support request. Visitor support is not covered by this aggregate. */
public record SupportTicket(UUID id, UUID studentId, String subject, String body) {
    public static SupportTicket create(UUID student, String subject, String body) {
        if (subject == null || subject.isBlank() || subject.length() > 100
            || body == null || body.isBlank() || body.length() > 2000) throw DomainException.invalid("request.invalid_fields");
        return new SupportTicket(UUID.randomUUID(), student, subject.strip(), body.strip());
    }
}
