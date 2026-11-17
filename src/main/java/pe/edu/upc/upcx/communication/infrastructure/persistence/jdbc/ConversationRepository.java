package pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.communication.domain.model.aggregates.Conversation;
import pe.edu.upc.upcx.communication.domain.model.entities.Message;

@Repository
public class ConversationRepository {
    private final JdbcClient db;

    public ConversationRepository(JdbcClient db) { this.db = db; }

    public Optional<Conversation> findById(UUID id) {
        return db.sql("SELECT c.id,c.listing_id,c.buyer_id,l.seller_id FROM conversations c JOIN listings l ON l.id=c.listing_id WHERE c.id=?")
            .param(id).query(Conversation.class).optional();
    }

    /** Serializes inserts and read markers so an incremental cursor never overtakes an earlier uncommitted send. */
    public Optional<Conversation> findForUpdate(UUID id) {
        return db.sql("SELECT c.id,c.listing_id,c.buyer_id,l.seller_id FROM conversations c JOIN listings l ON l.id=c.listing_id WHERE c.id=? FOR UPDATE OF c")
            .param(id).query(Conversation.class).optional();
    }

    public Optional<Message> delivery(UUID conversationId, UUID sender, UUID clientId) {
        return db.sql("SELECT id,conversation_id,sender_id,content,client_id,image_id,reply_to_id,voice_note_id FROM messages WHERE conversation_id=? AND sender_id=? AND client_id=?")
            .params(conversationId, sender, clientId).query(Message.class).optional();
    }

    public boolean hasMessageFrom(UUID conversationId, UUID messageId, UUID sender) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM messages WHERE id=? AND conversation_id=? AND sender_id=?)")
            .params(messageId, conversationId, sender).query(Boolean.class).single();
    }

    public boolean hasMessage(UUID conversationId, UUID messageId) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM messages WHERE id=? AND conversation_id=?)")
            .params(messageId, conversationId).query(Boolean.class).single();
    }

    /** The photo of a message and the conversation it was sent to, if the message carries one. */
    public Optional<PhotoOfMessage> photo(UUID messageId) {
        return db.sql("SELECT conversation_id,image_id FROM messages WHERE id=? AND image_id IS NOT NULL")
            .param(messageId).query(PhotoOfMessage.class).optional();
    }
    public record PhotoOfMessage(UUID conversationId, UUID imageId) {}

    /** The voice note of a message and the conversation it was sent to, if the message carries one. */
    public Optional<VoiceOfMessage> voice(UUID messageId) {
        return db.sql("SELECT conversation_id,voice_note_id FROM messages WHERE id=? AND voice_note_id IS NOT NULL")
            .param(messageId).query(VoiceOfMessage.class).optional();
    }
    public record VoiceOfMessage(UUID conversationId, UUID voiceNoteId) {}

    /** A buyer has one conversation per listing; contacting the seller again reuses it. */
    public void openIfAbsent(UUID id, UUID listingId, UUID buyerId) {
        db.sql("INSERT INTO conversations(id,listing_id,buyer_id) VALUES (?,?,?) ON CONFLICT (listing_id,buyer_id) DO NOTHING")
            .params(id, listingId, buyerId).update();
    }

    public void insert(Message message) {
        db.sql("INSERT INTO messages(id,conversation_id,sender_id,content,client_id,image_id,reply_to_id,voice_note_id) VALUES (?,?,?,?,?,?,?,?)")
            .params(java.util.Arrays.asList(message.id(), message.conversationId(), message.senderId(), message.content(), message.clientId(),
                message.imageId(), message.replyToId(), message.voiceNoteId())).update();
    }

    public java.util.Map<String,Object> message(UUID id) {
        return db.sql("SELECT m.*,v.duration_ms AS voice_duration_ms FROM messages m LEFT JOIN voice_notes v ON v.id=m.voice_note_id WHERE m.id=?")
            .param(id).query().singleRow();
    }

    public void markRead(UUID id, UUID student) {
        db.sql("INSERT INTO conversation_reads(conversation_id,student_id,read_at) VALUES (?,?,clock_timestamp()) ON CONFLICT (conversation_id,student_id) DO UPDATE SET read_at=excluded.read_at")
            .params(id, student).update();
    }

    /** Inboxes are ordered by the last thing that happened in each conversation, not only by messages. */
    public void recordActivity(UUID id) {
        db.sql("UPDATE conversations SET last_activity_at=clock_timestamp() WHERE id=?").param(id).update();
    }
}
