package pe.edu.upc.upcx.shared.domain.model.events;

import java.util.UUID;

/** An activity's recipient, published synchronously inside the transaction that caused it. */
public record NotificationRequested(UUID recipientId, String kind, UUID conversationId, UUID dealId, UUID actorId) {}
