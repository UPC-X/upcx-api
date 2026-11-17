package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Deal;
import pe.edu.upc.upcx.transactions.domain.model.events.DealEvent;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

/** Deals as aggregates, with the record of their steps. Times come from the clock after the listing lock, so they keep the order of the steps. */
@Repository
public class DealRepository {
    private final JdbcClient db;
    public record DealReference(UUID id, UUID conversationId) {}

    public DealRepository(JdbcClient db) { this.db = db; }

    /**
     * Agreed deals without any delivery confirmation whose meeting (or, without one, whose agreement) is older than the
     * cutoff, oldest first.
     */
    public List<DealReference> unconfirmedMeetingsBefore(OffsetDateTime cutoff) {
        return db.sql("SELECT id,conversation_id FROM deals WHERE status='agreed' AND NOT buyer_confirmed AND NOT seller_confirmed"
                + " AND COALESCE(meeting_at,agreed_at)<? ORDER BY COALESCE(meeting_at,agreed_at),id")
            .param(cutoff).query(DealReference.class).list();
    }

    public boolean hasActive(UUID conversationId) {
        return db.sql("SELECT count(*) FROM deals WHERE conversation_id=? AND status IN ('proposed','agreed')").param(conversationId)
            .query(Integer.class).single() > 0;
    }

    /** Coordinations of the conversation that fell through: cancelled or closed by a no-show. */
    public int countUnsuccessful(UUID conversationId) {
        return db.sql("SELECT count(*) FROM deals WHERE conversation_id=? AND status IN ('cancelled','no_show')").param(conversationId)
            .query(Integer.class).single();
    }

    /**
     * The deal a request names, locked; lock the listing first, since deals are always locked after the listing they
     * reserve. A request that names none acts on the conversation's only deal, so an older client never acts on a deal
     * it does not show. Empty when the conversation has no such deal.
     */
    public Optional<Deal> findNamedForUpdate(UUID conversationId, UUID dealId) {
        var id = dealId;
        if (id == null) {
            var ids = db.sql("SELECT id FROM deals WHERE conversation_id=? LIMIT 2").param(conversationId).query(UUID.class).list();
            if (ids.size() > 1) throw DomainException.conflict("deal.id_required");
            if (ids.isEmpty()) return Optional.empty();
            id = ids.get(0);
        }
        return db.sql("SELECT * FROM deals WHERE id=? AND conversation_id=? FOR UPDATE").params(id, conversationId)
            .query(DealRepository::deal).optional();
    }

    public int countActiveForListing(UUID listingId) {
        return db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=? AND d.status IN ('proposed','agreed')")
            .param(listingId).query(Integer.class).single();
    }

    /** Open deals where the student takes part, as buyer or as seller. */
    public int countOpenFor(UUID student) {
        return db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id"
            + " WHERE (c.buyer_id=? OR l.seller_id=?) AND d.status IN ('proposed','agreed')")
            .params(student, student).query(Integer.class).single();
    }

    public void insert(Deal deal) {
        var t = deal.terms();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted,proposer_id,revision) VALUES (?,?,?,?,?,?,?,?,?,?)")
            .params(deal.id(), deal.conversationId(), t.price(), t.campus(), t.meetingPoint(), t.meetingAt(), deal.buyerAccepted(), deal.sellerAccepted(),
                deal.proposerId(), deal.revision()).update();
        append(deal.takeEvents());
    }

    /**
     * A deal changes only through steps, so a deal without new steps is left as it is. The proposer is kept as it was:
     * revising the terms does not change who first proposed the meeting.
     */
    public void save(Deal deal) {
        var steps = deal.takeEvents();
        if (steps.isEmpty()) return;
        var t = deal.terms();
        db.sql("UPDATE deals SET price=?,campus=?,meeting_point=?,meeting_at=?,revision=?,status=?,buyer_accepted=?,seller_accepted=?,buyer_confirmed=?,seller_confirmed=?,agreed_at=?,updated_at=clock_timestamp() WHERE id=?")
            .params(t.price(), t.campus(), t.meetingPoint(), t.meetingAt(), deal.revision(), deal.status().value(), deal.buyerAccepted(), deal.sellerAccepted(),
                deal.buyerConfirmed(), deal.sellerConfirmed(), deal.agreedAt() == null ? null : deal.agreedAt().atOffset(ZoneOffset.UTC), deal.id()).update();
        append(steps);
    }

    private void append(List<DealEvent> steps) {
        for (var step : steps) {
            db.sql("INSERT INTO deal_events(id,deal_id,actor_id,type,reason) VALUES (?,?,?,?,?)")
                .params(step.id(), step.dealId(), step.actorId(), step.type().value(), step.reason()).update();
        }
    }

    private static Deal deal(ResultSet rs, int row) throws SQLException {
        var terms = new DealTerms(rs.getBigDecimal("price"), rs.getString("campus"), rs.getString("meeting_point"),
            rs.getObject("meeting_at", OffsetDateTime.class));
        var agreedAt = rs.getObject("agreed_at", OffsetDateTime.class);
        return new Deal(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class), rs.getObject("proposer_id", UUID.class), terms,
            rs.getInt("revision"), DealStatus.of(rs.getString("status")), rs.getBoolean("buyer_accepted"), rs.getBoolean("seller_accepted"),
            rs.getBoolean("buyer_confirmed"), rs.getBoolean("seller_confirmed"), agreedAt == null ? null : agreedAt.toInstant());
    }
}
