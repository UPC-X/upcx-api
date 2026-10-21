package pe.edu.upc.upcx.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.OperationMaintenance;
import pe.edu.upc.upcx.testing.SyntheticTrades;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class OperationMaintenanceTests {
    @Autowired JdbcClient db;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired OperationMaintenance maintenance;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    UUID seller, buyer, listing, conversation, otherConversation, stale, fresh;

    @BeforeEach
    void arrange() {
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student();
        buyer = trades.student();
        listing = trades.listing(seller, false);
        conversation = trades.conversation(buyer, listing);
        var otherListing = trades.listing(seller, false);
        otherConversation = trades.conversation(buyer, otherListing);
        stale = insertDeal(conversation, "clock_timestamp() - interval '8 days'");
        fresh = insertDeal(otherConversation, "clock_timestamp() + interval '1 day'");
        db.sql("UPDATE listings SET status='reserved', reserved_deal_id=? WHERE id=?").params(stale, listing).update();
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?,clock_timestamp() - interval '1 hour')")
            .params("expired-" + seller, seller).update();
        db.sql("INSERT INTO notifications(id,recipient_id,kind,conversation_id,deal_id,read_at,created_at) VALUES (?,?, 'deal_agreed', ?, ?, clock_timestamp() - interval '91 days', clock_timestamp() - interval '91 days')")
            .params(UUID.randomUUID(), buyer, otherConversation, fresh).update();
    }

    @AfterEach
    void clean() {
        db.sql("DELETE FROM notifications WHERE conversation_id IN (?,?)").params(conversation, otherConversation).update();
        db.sql("DELETE FROM sessions WHERE student_id=?").param(seller).update();
        trades.clean();
    }

    @Test
    void catchUpExpiresOnlyStaleUnconfirmedMeetingsAndPurgesOldRows() {
        maintenance.catchUp();
        assertThat(status(stale)).isEqualTo("cancelled");
        assertThat(status(fresh)).isEqualTo("agreed");
        assertThat(db.sql("SELECT actor_id IS NULL AND type='expired' FROM deal_events WHERE deal_id=?").param(stale).query(Boolean.class).single()).isTrue();
        assertThat(db.sql("SELECT count(*) FROM notifications WHERE kind='deal_expired' AND deal_id=?").param(stale).query(Integer.class).single()).isEqualTo(2);
        assertThat(db.sql("SELECT status FROM listings WHERE id=?").param(listing).query(String.class).single()).isEqualTo("available");
        assertThat(db.sql("SELECT count(*) FROM sessions WHERE token_hash=?").param("expired-" + seller).query(Integer.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM notifications WHERE deal_id=? AND kind='deal_agreed'").param(fresh).query(Integer.class).single()).isZero();
    }

    private UUID insertDeal(UUID thread, String meeting) {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted,status,proposer_id) VALUES (?,?,10,'Monterrico','Biblioteca',"
            + meeting + ",true,true,'agreed',?)").params(id, thread, buyer).update();
        return id;
    }

    private String status(UUID dealId) {
        return db.sql("SELECT status FROM deals WHERE id=?").param(dealId).query(String.class).single();
    }
}
