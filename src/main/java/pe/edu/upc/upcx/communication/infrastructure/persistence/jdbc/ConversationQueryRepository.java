package pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;

@Repository
public class ConversationQueryRepository {
    private final JdbcClient db;
    public record InboxPage(List<Map<String,Object>> items, long total) {}

    public ConversationQueryRepository(JdbcClient db) { this.db = db; }

    public Map<String,Object> byListingAndBuyer(UUID listingId, UUID buyerId) {
        return JdbcRows.single(db, "SELECT * FROM conversations WHERE listing_id=? AND buyer_id=?", listingId, buyerId);
    }

    /** The conversation with its listing and both names. Every mutable field and block state feed the polling validator, in one round trip. */
    public Map<String,Object> header(UUID id, UUID viewer) {
        return JdbcRows.single(db, "SELECT c.*,l.seller_id,l.title,l.campus,l.price,l.status AS listing_status,l.continuous,"
            + " l.image_id AS listing_photo_id,s.name AS seller_name,b.name AS buyer_name,"
            + " (s.deleted_at IS NOT NULL OR b.deleted_at IS NOT NULL OR EXISTS (SELECT 1 FROM student_blocks x WHERE"
            + " (x.blocker_id=c.buyer_id AND x.blocked_id=l.seller_id) OR (x.blocker_id=l.seller_id AND x.blocked_id=c.buyer_id))) AS contact_closed,"
            + " EXISTS (SELECT 1 FROM student_blocks x WHERE x.blocker_id=? AND x.blocked_id IN (c.buyer_id,l.seller_id)) AS blocked_by_me"
            + " FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id WHERE c.id=?", viewer, id);
    }

    /** The latest 200 messages, oldest first. */
    public List<Map<String,Object>> recentMessages(UUID id) {
        return db.sql("SELECT m.*,v.duration_ms AS voice_duration_ms FROM (SELECT * FROM messages WHERE conversation_id=? ORDER BY created_at DESC,id DESC LIMIT 200) m"
            + " LEFT JOIN voice_notes v ON v.id=m.voice_note_id ORDER BY m.created_at,m.id")
            .param(id).query().listOfRows();
    }

    public List<Map<String,Object>> messagesAfter(UUID id, UUID after, Pagination page) {
        if (after == null) return db.sql("SELECT m.*,v.duration_ms AS voice_duration_ms FROM messages m LEFT JOIN voice_notes v ON v.id=m.voice_note_id WHERE m.conversation_id=? ORDER BY m.created_at,m.id LIMIT ?")
            .params(id, page.limit()).query().listOfRows();
        var cursor = db.sql("SELECT created_at,id FROM messages WHERE id=? AND conversation_id=?").params(after, id).query().listOfRows();
        if (cursor.isEmpty()) throw DomainException.invalid("message.cursor_invalid");
        return db.sql("SELECT m.*,v.duration_ms AS voice_duration_ms FROM messages m LEFT JOIN voice_notes v ON v.id=m.voice_note_id"
            + " WHERE m.conversation_id=? AND (m.created_at,m.id)>(SELECT created_at,id FROM messages WHERE id=?) ORDER BY m.created_at,m.id LIMIT ?")
            .params(id, after, page.limit()).query().listOfRows();
    }

    public List<Map<String,Object>> inbox(UUID student, Pagination page) {
        return inboxPage(student, null, false, page).items();
    }

    public InboxPage inboxPage(UUID student, UUID listingId, boolean unread, Pagination page) {
        var base = "SELECT c.*,l.title,s.name AS seller_name,b.name AS buyer_name,"
            + " (s.deleted_at IS NOT NULL OR b.deleted_at IS NOT NULL OR EXISTS (SELECT 1 FROM student_blocks x WHERE (x.blocker_id=c.buyer_id AND x.blocked_id=l.seller_id) OR (x.blocker_id=l.seller_id AND x.blocked_id=c.buyer_id))) AS contact_closed,"
            + " EXISTS (SELECT 1 FROM student_blocks x WHERE x.blocker_id=? AND x.blocked_id IN (c.buyer_id,l.seller_id)) AS blocked_by_me,"
            + " (SELECT m.content FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC,m.id DESC LIMIT 1) AS last_message,"
            + " coalesce((SELECT m.image_id IS NOT NULL FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC,m.id DESC LIMIT 1),false) AS last_message_has_photo,"
            + " coalesce((SELECT m.voice_note_id IS NOT NULL FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC,m.id DESC LIMIT 1),false) AS last_message_has_voice,"
            + " (SELECT max(m.created_at) FROM messages m WHERE m.conversation_id=c.id) AS last_message_at,"
            + " (SELECT count(*) FROM messages m WHERE m.conversation_id=c.id AND m.sender_id<>?"
            + "   AND m.created_at > coalesce((SELECT r.read_at FROM conversation_reads r WHERE r.conversation_id=c.id AND r.student_id=?),'-infinity')) AS unread_count"
            + " FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id"
            + " WHERE c.buyer_id=? OR l.seller_id=?";
        var filter = " FROM (" + base + ") inbox WHERE (CAST(? AS uuid) IS NULL OR listing_id=?) AND (NOT ? OR unread_count>0)";
        var args = new ArrayList<Object>(Arrays.asList(student, student, student, student, student, listingId, listingId, unread));
        var total = db.sql("SELECT count(*)" + filter).params(args.toArray()).query(Long.class).single();
        args.add(page.limit()); args.add(page.offset());
        var items = db.sql("SELECT *" + filter + " ORDER BY last_activity_at DESC,id DESC LIMIT ? OFFSET ?")
            .params(args.toArray()).query().listOfRows();
        return new InboxPage(items, total);
    }
}
