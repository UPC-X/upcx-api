package pe.edu.upc.upcx.support.domain.model.aggregates;

import java.util.Set;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A student's request to review someone's conduct, optionally about one conversation or message. It applies no sanction. */
public record StudentReport(UUID id, UUID reporterId, UUID reportedId, UUID conversationId, UUID messageId, String reason, String detail) {
    private static final Set<String> REASONS = Set.of("harassment", "threats", "fraud", "spam", "inappropriate", "other");

    public static StudentReport create(UUID reporter, UUID reported, UUID conversation, UUID message, String reason, String detail) {
        if (reporter.equals(reported)) throw DomainException.forbidden("report.self");
        if (reason == null || !REASONS.contains(reason)) throw DomainException.invalid("report.reason_invalid");
        if (message != null && conversation == null) throw DomainException.invalid("request.invalid_fields");
        if (detail != null && detail.length() > 1000) throw DomainException.invalid("request.invalid_fields");
        return new StudentReport(UUID.randomUUID(), reporter, reported, conversation, message, reason, detail == null || detail.isBlank() ? null : detail.strip());
    }
}
