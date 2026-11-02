package pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;

@Repository
public class NotificationRepository {
    private final JdbcClient db;
    public record NotificationPage(List<Map<String,Object>> items, long total) {}

    public NotificationRepository(JdbcClient db) { this.db = db; }

    public void insert(NotificationRequested event) {
        db.sql("INSERT INTO notifications(id,recipient_id,kind,conversation_id,deal_id,actor_id) VALUES (?,?,?,?,?,?)")
            .params(UUID.randomUUID(), event.recipientId(), event.kind(), event.conversationId(), event.dealId(), event.actorId()).update();
    }

    public NotificationPage list(UUID recipient, boolean unread, Pagination page) {
        var filter = " WHERE n.recipient_id=?" + (unread ? " AND n.read_at IS NULL" : "");
        var total = db.sql("SELECT count(*) FROM notifications n" + filter).param(recipient).query(Long.class).single();
        var items = db.sql("SELECT n.id,n.kind,n.deal_id,n.conversation_id,n.actor_id,n.read_at,n.created_at,"
            + " s.name AS actor_name,l.title AS listing_title FROM notifications n LEFT JOIN students s ON s.id=n.actor_id"
            + " JOIN conversations c ON c.id=n.conversation_id JOIN listings l ON l.id=c.listing_id" + filter
            + " ORDER BY n.created_at DESC,n.id DESC LIMIT ? OFFSET ?")
            .params(recipient, page.limit(), page.offset()).query().listOfRows();
        return new NotificationPage(items, total);
    }

    /** Unknown ids and other students' notifications never change. Empty ids marks nothing; null marks all. */
    public void markRead(UUID recipient, List<UUID> ids) {
        if (ids != null && ids.isEmpty()) return;
        var args = new ArrayList<Object>(); args.add(recipient);
        var filter = "";
        if (ids != null) {
            filter = " AND id IN (" + String.join(",", Collections.nCopies(ids.size(), "?")) + ")";
            args.addAll(ids);
        }
        db.sql("UPDATE notifications SET read_at=clock_timestamp() WHERE recipient_id=? AND read_at IS NULL" + filter)
            .params(args.toArray()).update();
    }

    /** Notifications read more than {@code retention} ago. Unread ones are never deleted. */
    public int deleteReadLongerThan(Duration retention) {
        return db.sql("DELETE FROM notifications WHERE read_at < ?").param(OffsetDateTime.now(ZoneOffset.UTC).minus(retention)).update();
    }

    public void deleteAllFor(UUID recipient) {
        db.sql("DELETE FROM notifications WHERE recipient_id=?").param(recipient).update();
    }

    public Map<String,Object> summary(UUID recipient) {
        return JdbcRows.single(db, "WITH unread AS (SELECT c.id,count(m.id) AS total FROM conversations c"
            + " JOIN listings l ON l.id=c.listing_id JOIN messages m ON m.conversation_id=c.id AND m.sender_id<>?"
            + " LEFT JOIN conversation_reads r ON r.conversation_id=c.id AND r.student_id=?"
            + " WHERE (c.buyer_id=? OR l.seller_id=?) AND m.created_at>coalesce(r.read_at,'-infinity') GROUP BY c.id)"
            + " SELECT (SELECT count(*) FROM notifications WHERE recipient_id=? AND read_at IS NULL) AS unread_notifications,"
            + " count(*) AS unread_conversations,coalesce(sum(total),0)::bigint AS unread_messages FROM unread",
            recipient, recipient, recipient, recipient, recipient);
    }
}
