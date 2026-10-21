package pe.edu.upc.upcx.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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
import pe.edu.upc.upcx.shared.infrastructure.scheduling.MaintenanceTask;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.OperationScheduler;
import pe.edu.upc.upcx.testing.SyntheticTrades;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class OperationSchedulerTests {
    @Autowired JdbcClient db;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired OperationScheduler scheduler;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    UUID seller, buyer, listing, conversation, otherConversation, halfConversation, stale, fresh, halfConfirmed;

    @BeforeEach
    void arrange() {
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student();
        buyer = trades.student();
        listing = trades.listing(seller, false);
        conversation = trades.conversation(buyer, listing);
        otherConversation = trades.conversation(buyer, trades.listing(seller, false));
        var halfListing = trades.listing(seller, false);
        halfConversation = trades.conversation(buyer, halfListing);
        stale = insertDeal(conversation, "clock_timestamp() - interval '8 days'", false);
        fresh = insertDeal(otherConversation, "clock_timestamp() + interval '1 day'", false);
        halfConfirmed = insertDeal(halfConversation, "clock_timestamp() - interval '8 days'", true);
        db.sql("UPDATE listings SET status='reserved', reserved_deal_id=? WHERE id=?").params(stale, listing).update();
        db.sql("UPDATE listings SET status='reserved', reserved_deal_id=? WHERE id=?").params(halfConfirmed, halfListing).update();
        insertSession("ended-" + seller, "clock_timestamp() - interval '1 hour'");
        insertSession("valid-" + seller, "clock_timestamp() + interval '1 hour'");
        insertNotification(buyer, otherConversation, fresh, "clock_timestamp() - interval '91 days'");
        insertNotification(seller, otherConversation, fresh, "clock_timestamp() - interval '30 days'");
        insertNotification(seller, otherConversation, fresh, null);
    }

    @AfterEach
    void clean() {
        for (var student : List.of(seller, buyer)) {
            db.sql("DELETE FROM notifications WHERE recipient_id=?").param(student).update();
            db.sql("DELETE FROM challenges WHERE student_id=?").param(student).update();
        }
        trades.clean();
    }

    @Test
    void catchUpExpiresOnlyStaleUnconfirmedMeetings() {
        scheduler.catchUp();
        assertThat(status(stale)).isEqualTo("cancelled");
        assertThat(db.sql("SELECT actor_id IS NULL AND type='expired' FROM deal_events WHERE deal_id=?").param(stale).query(Boolean.class).single()).isTrue();
        assertThat(db.sql("SELECT recipient_id FROM notifications WHERE kind='deal_expired' AND deal_id=? AND actor_id IS NULL")
            .param(stale).query(UUID.class).list()).containsExactlyInAnyOrder(buyer, seller);
        assertThat(db.sql("SELECT status FROM listings WHERE id=?").param(listing).query(String.class).single()).isEqualTo("available");
        assertThat(status(fresh)).isEqualTo("agreed");
        assertThat(status(halfConfirmed)).as("one confirmation keeps the deal open").isEqualTo("agreed");

        scheduler.catchUp();
        assertThat(db.sql("SELECT count(*) FROM notifications WHERE kind='deal_expired' AND deal_id=?").param(stale).query(Integer.class).single())
            .as("a second run finds nothing left to expire").isEqualTo(2);
    }

    @Test
    void catchUpPurgesEndedSessionsAndOldReadNotificationsOnly() {
        scheduler.catchUp();
        assertThat(db.sql("SELECT token_hash FROM sessions WHERE student_id=?").param(seller).query(String.class).list())
            .containsExactly("valid-" + seller);
        assertThat(db.sql("SELECT count(*) FROM notifications WHERE deal_id=? AND kind='deal_agreed'").param(fresh).query(Integer.class).single())
            .as("the recent read one and the unread one stay").isEqualTo(2);
    }

    @Test
    void anExpiredSignUpCodeSurvivesADaySoANewCodeKeepsTheSignUp() {
        var recent = insertChallenge(buyer, "clock_timestamp() - interval '1 hour'");
        insertChallenge(buyer, "clock_timestamp() - interval '2 days'");
        scheduler.catchUp();
        assertThat(db.sql("SELECT id FROM challenges WHERE student_id=?").param(buyer).query(UUID.class).list()).containsExactly(recent);
    }

    @Test
    void aFailingTaskNeitherStopsTheOthersNorTheCaller() {
        var ran = new AtomicInteger();
        MaintenanceTask failing = () -> { throw new IllegalStateException("synthetic failure"); };
        MaintenanceTask counting = ran::incrementAndGet;
        new OperationScheduler(List.of(failing, counting, failing, counting)).catchUp();
        assertThat(ran).hasValue(2);
    }

    private UUID insertDeal(UUID thread, String meeting, boolean sellerConfirmed) {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted,seller_confirmed,status,proposer_id)"
            + " VALUES (?,?,10,'Monterrico','Biblioteca'," + meeting + ",true,true,?,'agreed',?)").params(id, thread, sellerConfirmed, buyer).update();
        return id;
    }

    private void insertSession(String token, String expiresAt) {
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?," + expiresAt + ")").params(token, seller).update();
    }

    private void insertNotification(UUID recipient, UUID thread, UUID deal, String readAt) {
        db.sql("INSERT INTO notifications(id,recipient_id,kind,conversation_id,deal_id,read_at) VALUES (?,?,'deal_agreed',?,?," + readAt + ")")
            .params(UUID.randomUUID(), recipient, thread, deal).update();
    }

    private UUID insertChallenge(UUID student, String expiresAt) {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO challenges(id,student_id,purpose,secret_hash,expires_at,pending_name,pending_password_hash)"
            + " VALUES (?,?,'verify','synthetic-hash'," + expiresAt + ",'Estudiante sintético','synthetic-password-hash')").params(id, student).update();
        return id;
    }

    private String status(UUID dealId) {
        return db.sql("SELECT status FROM deals WHERE id=?").param(dealId).query(String.class).single();
    }
}
