package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Deal;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

@Repository
public class DealRepository {
    private final JdbcClient db;

    public DealRepository(JdbcClient db) { this.db = db; }

    public boolean existsFor(UUID conversationId) {
        return db.sql("SELECT count(*) FROM deals WHERE conversation_id=?").param(conversationId).query(Integer.class).single() > 0;
    }

    /** Lock the listing first: deals are always locked after the listing they reserve. */
    public Optional<Deal> findByConversationForUpdate(UUID conversationId) {
        return db.sql("SELECT * FROM deals WHERE conversation_id=? FOR UPDATE").param(conversationId).query(DealRepository::deal).optional();
    }

    public int countActiveForListing(UUID listingId) {
        return db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=? AND d.status IN ('proposed','agreed')")
            .param(listingId).query(Integer.class).single();
    }

    public void insert(Deal deal) {
        var t = deal.terms();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted,proposer_id) VALUES (?,?,?,?,?,?,?,?,?)")
            .params(deal.id(), deal.conversationId(), t.price(), t.campus(), t.meetingPoint(), t.meetingAt(), deal.buyerAccepted(), deal.sellerAccepted(),
                deal.proposerId()).update();
    }

    // The proposer is kept as it was: revising the terms does not change who first proposed the meeting.
    public void save(Deal deal) {
        var t = deal.terms();
        db.sql("UPDATE deals SET price=?,campus=?,meeting_point=?,meeting_at=?,status=?,buyer_accepted=?,seller_accepted=?,buyer_confirmed=?,seller_confirmed=? WHERE id=?")
            .params(t.price(), t.campus(), t.meetingPoint(), t.meetingAt(), deal.status().value(), deal.buyerAccepted(), deal.sellerAccepted(),
                deal.buyerConfirmed(), deal.sellerConfirmed(), deal.id()).update();
    }

    private static Deal deal(ResultSet rs, int row) throws SQLException {
        var terms = new DealTerms(rs.getBigDecimal("price"), rs.getString("campus"), rs.getString("meeting_point"),
            rs.getObject("meeting_at", OffsetDateTime.class));
        return new Deal(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class), rs.getObject("proposer_id", UUID.class), terms,
            DealStatus.of(rs.getString("status")), rs.getBoolean("buyer_accepted"), rs.getBoolean("seller_accepted"),
            rs.getBoolean("buyer_confirmed"), rs.getBoolean("seller_confirmed"));
    }
}
