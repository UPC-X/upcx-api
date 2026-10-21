package pe.edu.upc.upcx.communication.domain.model.entities;

import java.util.UUID;

/** A chat message. Messages are never edited, so the record is the whole entity. */
public record Message(UUID id, UUID conversationId, UUID senderId, String content) {
    public static Message post(UUID conversationId, UUID senderId, String content) {
        return new Message(UUID.randomUUID(), conversationId, senderId, content.strip());
    }
}
