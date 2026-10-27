package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;

/**
 * A student's public reputation and private history, computed from completed deals. A student who bought or sold to
 * the same person several times counts once in the reputation, with the latest review they wrote.
 */
@Repository
public class ReputationQueryRepository {
    // Reviews a student received from the other participant of a completed deal, the latest of each author.
    private static final String RECEIVED = " FROM (SELECT DISTINCT ON (r.reviewer_id) r.* FROM reviews r JOIN deals d ON d.id=r.deal_id"
        + " JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id"
        + " WHERE d.status='completed' AND (CASE WHEN r.reviewer_id=c.buyer_id THEN l.seller_id ELSE c.buyer_id END)=?"
        + " ORDER BY r.reviewer_id,r.created_at DESC,r.id DESC) r";
    private final JdbcClient db;

    public ReputationQueryRepository(JdbcClient db) { this.db = db; }

    public Map<String,Object> profile(UUID id, Pagination page) {
        var profile = new LinkedHashMap<>(JdbcRows.single(db, "SELECT id,name,campus,career,cycle FROM students WHERE id=? AND verified", id));
        profile.put("active_listings_count", db.sql("SELECT count(*) FROM listings WHERE seller_id=? AND status IN ('available','reserved')").param(id).query(Long.class).single());
        profile.put("sales_count", db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id WHERE d.status='completed' AND l.seller_id=?").param(id).query(Long.class).single());
        profile.put("completed_deals_count", db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id WHERE d.status='completed' AND (l.seller_id=? OR c.buyer_id=?)")
            .params(id, id).query(Long.class).single());
        profile.putAll(JdbcRows.single(db, "SELECT coalesce(round(avg(r.rating),2),0) AS rating,count(*) AS review_count" + RECEIVED, id));
        var breakdown = new LinkedHashMap<String,Object>();
        for (int stars = 1; stars <= 5; stars++) breakdown.put(String.valueOf(stars), 0L);
        db.sql("SELECT r.rating,count(*) AS total" + RECEIVED + " GROUP BY r.rating").param(id).query().listOfRows()
            .forEach(count -> breakdown.put(String.valueOf(count.get("rating")), count.get("total")));
        profile.put("rating_breakdown", breakdown);
        // Declarations, not sanctions: deals the other participant closed saying this student did not come.
        profile.put("no_show_declarations", db.sql("SELECT count(*) FROM deal_events e JOIN deals d ON d.id=e.deal_id JOIN conversations c ON c.id=d.conversation_id"
            + " JOIN listings l ON l.id=c.listing_id WHERE e.type='no_show_reported' AND (CASE WHEN e.actor_id=c.buyer_id THEN l.seller_id ELSE c.buyer_id END)=?")
            .param(id).query(Long.class).single());
        profile.put("reviews", db.sql("SELECT r.id,r.reviewer_id,r.rating,r.comment,r.created_at,s.name AS reviewer_name" + RECEIVED
            + " JOIN students s ON s.id=r.reviewer_id ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?")
            .params(id, page.limit(), page.offset()).query().listOfRows());
        return profile;
    }

    // Buyers see the seller as counterpart; sellers see the buyer.
    public List<Map<String,Object>> history(UUID student, boolean buying, Pagination page) {
        var mine = buying ? "c.buyer_id" : "l.seller_id";
        var theirs = buying ? "l.seller_id" : "c.buyer_id";
        return db.sql("SELECT d.id AS deal_id,c.id AS conversation_id,l.id AS listing_id,l.title,d.price,d.campus,d.meeting_at,s.name AS counterpart_name,"
            + " EXISTS (SELECT 1 FROM reviews r WHERE r.deal_id=d.id AND r.reviewer_id=?) AS reviewed"
            + " FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=" + theirs
            + " WHERE d.status='completed' AND " + mine + "=? ORDER BY d.meeting_at DESC,d.id DESC LIMIT ? OFFSET ?")
            .params(student, student, page.limit(), page.offset()).query().listOfRows();
    }
}
