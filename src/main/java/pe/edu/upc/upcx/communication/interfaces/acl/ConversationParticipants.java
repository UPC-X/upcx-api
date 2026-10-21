package pe.edu.upc.upcx.communication.interfaces.acl;

import java.util.UUID;

/** Who takes part in a conversation and on which listing, for the deals negotiated in it. */
public record ConversationParticipants(UUID id, UUID listingId, UUID buyerId, UUID sellerId) {
    public boolean isBuyer(UUID student) { return buyerId.equals(student); }
}
