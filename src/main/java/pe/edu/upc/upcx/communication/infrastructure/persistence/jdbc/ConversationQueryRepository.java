package pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;

@Repository
public class ConversationQueryRepository {
    private final JdbcClient db;

    public ConversationQueryRepository(JdbcClient db) { this.db = db; }

    public Map<String,Object> byListingAndBuyer(UUID listingId, UUID buyerId) {
        return JdbcRows.single(db, "SELECT * FROM conversations WHERE listing_id=? AND buyer_id=?", listingId, buyerId);
    }

    /** The conversation with its listing and both names, as the top of the detail shows it. */
    public Map<String,Object> header(UUID id) {
        return JdbcRows.single(db, "SELECT c.*,l.seller_id,l.title,l.campus,l.price,l.status AS listing_status,l.continuous,s.name AS seller_name,b.name AS buyer_name FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id WHERE c.id=?", id);
    }

    /** The latest 200 messages, oldest first. */
    public List<Map<String,Object>> recentMessages(UUID id) {
        return db.sql("SELECT * FROM (SELECT * FROM messages WHERE conversation_id=? ORDER BY created_at DESC LIMIT 200) recent ORDER BY created_at")
            .param(id).query().listOfRows();
    }

    public List<Map<String,Object>> inbox(UUID student, Pagination page) {
        return db.sql("SELECT c.*,l.title,s.name AS seller_name,b.name AS buyer_name,"
            + " (SELECT m.content FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC,m.id DESC LIMIT 1) AS last_message,"
            + " (SELECT max(m.created_at) FROM messages m WHERE m.conversation_id=c.id) AS last_message_at,"
            + " (SELECT count(*) FROM messages m WHERE m.conversation_id=c.id AND m.sender_id<>?"
            + "   AND m.created_at > coalesce((SELECT r.read_at FROM conversation_reads r WHERE r.conversation_id=c.id AND r.student_id=?),'-infinity')) AS unread_count"
            + " FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id"
            + " WHERE c.buyer_id=? OR l.seller_id=? ORDER BY c.last_activity_at DESC,c.id DESC LIMIT ? OFFSET ?")
            .params(student, student, student, student, page.limit(), page.offset()).query().listOfRows();
    }
}
