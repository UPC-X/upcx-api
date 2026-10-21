package pe.edu.upc.upcx.support.domain.model.aggregates;

import java.util.Set;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A student's request to review a listing, with an optional explanation. It applies no sanction. */
public record Report(UUID id, UUID reporterId, UUID listingId, String reason, String detail) {
    private static final Set<String> REASONS = Set.of("prohibited_item", "misleading", "suspected_fraud", "offensive", "other");

    public static Report create(UUID reporter, UUID listing, String reason, String detail) {
        if (reason == null || !REASONS.contains(reason)) throw DomainException.invalid("report.reason_invalid");
        if (detail != null && detail.length() > 1000) throw DomainException.invalid("request.invalid_fields");
        return new Report(UUID.randomUUID(), reporter, listing, reason, detail == null || detail.isBlank() ? null : detail.strip());
    }
}
