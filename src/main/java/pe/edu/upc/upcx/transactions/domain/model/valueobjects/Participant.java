package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import java.util.UUID;

/** A student acting on a deal, and on which side of the conversation they are. */
public record Participant(UUID id, boolean buyer) {}
