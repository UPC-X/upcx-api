package pe.edu.upc.upcx.transactions.domain.model.events;

import java.util.UUID;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealEventType;

/**
 * One step taken on a deal: by a participant, or by the system when the actor is null. A cancellation keeps the reason
 * the participant gave, if any.
 */
public record DealEvent(UUID id, UUID dealId, UUID actorId, DealEventType type, String reason) {
    public static DealEvent of(UUID dealId, UUID actorId, DealEventType type, String reason) {
        return new DealEvent(UUID.randomUUID(), dealId, actorId, type, reason);
    }
}
