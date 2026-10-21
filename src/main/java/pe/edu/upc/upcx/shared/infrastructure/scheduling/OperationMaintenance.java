package pe.edu.upc.upcx.shared.infrastructure.scheduling;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;

/** Removes expired access data and closes meetings nobody confirmed. */
@Service
public class OperationMaintenance {
    private final JdbcClient db;
    private final MarketplaceContextFacade marketplace;
    private final TransactionTemplate transactions;

    public OperationMaintenance(JdbcClient db, MarketplaceContextFacade marketplace, PlatformTransactionManager manager) {
        this.db = db;
        this.marketplace = marketplace;
        this.transactions = new TransactionTemplate(manager);
    }

    public void catchUp() {
        transactions.executeWithoutResult(status -> {
            db.sql("DELETE FROM sessions WHERE expires_at < clock_timestamp()").update();
            db.sql("DELETE FROM challenges WHERE expires_at < clock_timestamp()").update();
            db.sql("DELETE FROM notifications WHERE read_at IS NOT NULL AND read_at < clock_timestamp() - interval '90 days'").update();
        });
        for (var dealId : db.sql("SELECT d.id FROM deals d WHERE d.status='agreed' AND NOT d.buyer_confirmed AND NOT d.seller_confirmed"
            + " AND d.meeting_at < clock_timestamp() - interval '7 days' ORDER BY d.id").query(UUID.class).list()) {
            transactions.executeWithoutResult(status -> expire(dealId));
        }
    }

    /** Listing lock first, then the deal, matching every other coordination. */
    private void expire(UUID dealId) {
        var listingId = db.sql("SELECT c.listing_id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE d.id=?")
            .param(dealId).query(UUID.class).optional();
        if (listingId.isEmpty()) return;
        marketplace.lockForCoordination(listingId.get());
        var stillOpen = db.sql("SELECT conversation_id FROM deals WHERE id=? AND status='agreed' AND NOT buyer_confirmed AND NOT seller_confirmed"
            + " AND meeting_at < clock_timestamp() - interval '7 days' FOR UPDATE")
            .param(dealId).query(UUID.class).optional();
        if (stillOpen.isEmpty()) return;
        var conversationId = stillOpen.get();
        db.sql("UPDATE deals SET status='cancelled', updated_at=clock_timestamp() WHERE id=?").param(dealId).update();
        db.sql("INSERT INTO deal_events(id,deal_id,actor_id,type) VALUES (?,?,NULL,'expired')")
            .params(UUID.randomUUID(), dealId).update();
        var parties = db.sql("SELECT c.buyer_id, l.seller_id FROM conversations c JOIN listings l ON l.id=c.listing_id WHERE c.id=?")
            .param(conversationId).query().singleRow();
        notify((UUID) parties.get("buyer_id"), conversationId, dealId);
        notify((UUID) parties.get("seller_id"), conversationId, dealId);
        marketplace.release(listingId.get(), dealId);
    }

    private void notify(UUID recipient, UUID conversationId, UUID dealId) {
        db.sql("INSERT INTO notifications(id,recipient_id,kind,conversation_id,deal_id,actor_id) VALUES (?,?,?,?,?,NULL)")
            .params(UUID.randomUUID(), recipient, "deal_expired", conversationId, dealId).update();
    }
}
