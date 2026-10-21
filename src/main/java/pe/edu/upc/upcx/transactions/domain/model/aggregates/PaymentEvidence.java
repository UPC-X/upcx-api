package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import java.util.UUID;

/** A receipt a participant attaches while the deal is agreed. Only the two participants can see it. */
public record PaymentEvidence(UUID id, UUID conversationId, UUID dealId, UUID authorId, UUID imageId) {
    public static PaymentEvidence attach(UUID conversationId, UUID dealId, UUID authorId, UUID imageId) {
        return new PaymentEvidence(UUID.randomUUID(), conversationId, dealId, authorId, imageId);
    }
}
