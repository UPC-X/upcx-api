package pe.edu.upc.upcx.communication.domain.model.entities;

import java.util.UUID;

/**
 * A chat message: words, a photo or both, or a voice note, optionally answering an earlier message of its conversation. Messages are
 * never edited, so the record is the whole entity.
 */
public record Message(UUID id, UUID conversationId, UUID senderId, String content, UUID clientId, UUID imageId, UUID replyToId,
                      UUID voiceNoteId) {
    public static Message post(UUID conversationId, UUID senderId, String content) {
        return post(conversationId, senderId, content, null);
    }
    public static Message post(UUID conversationId, UUID senderId, String content, UUID clientId) {
        return new Message(UUID.randomUUID(), conversationId, senderId, content.strip(), clientId, null, null, null);
    }
    public static Message reply(UUID conversationId, UUID senderId, String content, UUID clientId, UUID replyToId) {
        return new Message(UUID.randomUUID(), conversationId, senderId, content.strip(), clientId, null, replyToId, null);
    }
    /** The caption is optional: a photo may go without words. */
    public static Message photo(UUID conversationId, UUID senderId, UUID imageId, String caption, UUID clientId, UUID replyToId) {
        return new Message(UUID.randomUUID(), conversationId, senderId, caption == null ? "" : caption.strip(), clientId, imageId, replyToId, null);
    }
    /** A voice note says it all: it carries no words. */
    public static Message voice(UUID conversationId, UUID senderId, UUID voiceNoteId, UUID clientId, UUID replyToId) {
        return new Message(UUID.randomUUID(), conversationId, senderId, "", clientId, null, replyToId, voiceNoteId);
    }
}
