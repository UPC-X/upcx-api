package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import java.util.UUID;

/** One participant's rating of the other after a completed delivery. Each participant reviews a deal once; the comment is optional. */
public record Review(UUID id, UUID dealId, UUID reviewerId, int rating, String comment) {
    public static Review write(UUID dealId, UUID reviewerId, int rating, String comment) {
        return new Review(UUID.randomUUID(), dealId, reviewerId, rating, comment == null || comment.isBlank() ? null : comment.strip());
    }
}
