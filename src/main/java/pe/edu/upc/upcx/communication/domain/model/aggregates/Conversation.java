package pe.edu.upc.upcx.communication.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** The thread between one buyer and the seller of one listing. Nobody else reads or writes in it. */
public record Conversation(UUID id, UUID listingId, UUID buyerId, UUID sellerId) {
    public void ensureParticipant(UUID student) {
        if (!buyerId.equals(student) && !sellerId.equals(student)) throw DomainException.forbidden("access.not_yours");
    }

    public boolean isBuyer(UUID student) { return buyerId.equals(student); }
}
