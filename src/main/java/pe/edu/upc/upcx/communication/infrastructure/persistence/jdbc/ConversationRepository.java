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

    /** A buyer has one conversation per listing; contacting the seller again reuses it. */
    public void openIfAbsent(UUID id, UUID listingId, UUID buyerId) {
        db.sql("INSERT INTO conversations(id,listing_id,buyer_id) VALUES (?,?,?) ON CONFLICT (listing_id,buyer_id) DO NOTHING")
            .params(id, listingId, buyerId).update();
    }

    public void insert(Message message) {
        db.sql("INSERT INTO messages(id,conversation_id,sender_id,content) VALUES (?,?,?,?)")
            .params(message.id(), message.conversationId(), message.senderId(), message.content()).update();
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
