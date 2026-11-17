package pe.edu.upc.upcx.testing;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.CurrentTerms;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.domain.model.commands.SaveListingCommand;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

/** Synthetic students, listings and conversations for the transaction tests, committed and removed afterwards. */
public class SyntheticTrades {
    private final JdbcClient db;
    private final ListingCommandService listings;
    private final ConversationCommandService conversations;
    private final ConversationQueryService inbox;
    private final List<UUID> students = new ArrayList<>();
    private final List<UUID> published = new ArrayList<>();

    public SyntheticTrades(JdbcClient db, ListingCommandService listings, ConversationCommandService conversations, ConversationQueryService inbox) {
        this.db = db; this.listings = listings; this.conversations = conversations; this.inbox = inbox;
    }

    public UUID student() {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,verified) VALUES (?,?,?,true)")
            .params(id, "synthetic-trade-" + id + "@upc.edu.pe", "Estudiante sintético").update();
        acceptTerms(db, id);
        students.add(id);
        return id;
    }

    /** Most scenarios are about what comes after accepting the terms. */
    public static void acceptTerms(JdbcClient db, UUID student) {
        db.sql("INSERT INTO terms_acceptances(student_id,version) VALUES (?,?)").params(student, CurrentTerms.VERSION).update();
    }

    /** A listing at the Monterrico campus; a continuous one is a tutoring offer. */
    public UUID listing(UUID seller, boolean continuous) {
        var image = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key) VALUES (?,?,'image/png',?)").params(image, seller, image + ".png").update();
        var listing = continuous
            ? listings.publish(seller, new SaveListingCommand("Tutoría sintética", "Oferta continua sintética", new BigDecimal("25.00"),
                "Monterrico", "Otros", null, image, null, "tutoring", true))
            : listings.publish(seller, new SaveListingCommand("Calculadora sintética", "Aviso sintético", new BigDecimal("60.00"),
                "Monterrico", "Tecnología", "Usado", image, null, null, null));
        published.add(listing);
        return listing;
    }

    public UUID conversation(UUID buyer, UUID listing) {
        conversations.contact(buyer, listing);
        return (UUID) inbox.opened(listing, buyer).get("id");
    }

    public static DealTerms terms(String point) {
        return new DealTerms(new BigDecimal("60.00"), "Monterrico", point, OffsetDateTime.now().plusDays(1));
    }

    /**
     * Runs the step in its own transaction on a worker, naming the connection so the test can see it wait for a
     * lock. The caller holds the lock until every competing step is waiting, then lets them race for it.
     */
    public <T> Future<T> racing(ExecutorService workers, TransactionTemplate tx, String application, Callable<T> step) {
        return workers.submit(() -> tx.execute(status -> {
            db.sql("SELECT set_config('application_name',?,true)").param(application).query().singleRow();
            try {
                return step.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }));
    }

    public void waitForBlocked(String application, int expected) {
        var deadline = Instant.now().plusSeconds(10);
        while (Instant.now().isBefore(deadline)) {
            // PostgreSQL caches activity statistics until cleared within a transaction.
            db.sql("SELECT pg_stat_clear_snapshot()").query().singleRow();
            var blocked = db.sql("SELECT count(*) FROM pg_stat_activity WHERE application_name=? AND wait_event_type='Lock'")
                .param(application).query(Integer.class).single();
            if (blocked >= expected) return;
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while coordinating the synthetic race", e);
            }
        }
        throw new AssertionError("The competing steps did not reach the held lock");
    }

    public void clean() {
        for (var listing : published) {
            var deals = "(SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)";
            var threads = "(SELECT id FROM conversations WHERE listing_id=?)";
            db.sql("UPDATE listings SET reserved_deal_id=NULL WHERE id=?").param(listing).update();
            db.sql("DELETE FROM reviews WHERE deal_id IN " + deals).param(listing).update();
            db.sql("DELETE FROM deal_events WHERE deal_id IN " + deals).param(listing).update();
            // Corrections point at the receipt they correct, so they go first.
            db.sql("DELETE FROM payment_evidences WHERE replaces_id IS NOT NULL AND conversation_id IN " + threads).param(listing).update();
            db.sql("DELETE FROM payment_evidences WHERE conversation_id IN " + threads).param(listing).update();
            db.sql("DELETE FROM deals WHERE conversation_id IN " + threads).param(listing).update();
            db.sql("DELETE FROM messages WHERE conversation_id IN " + threads).param(listing).update();
            db.sql("DELETE FROM conversation_reads WHERE conversation_id IN " + threads).param(listing).update();
            db.sql("DELETE FROM conversations WHERE listing_id=?").param(listing).update();
            db.sql("DELETE FROM favorites WHERE listing_id=?").param(listing).update();
            db.sql("DELETE FROM listings WHERE id=?").param(listing).update();
        }
        for (var student : students) {
            db.sql("DELETE FROM sessions WHERE student_id=?").param(student).update();
            db.sql("DELETE FROM images WHERE owner_id=?").param(student).update();
            db.sql("DELETE FROM voice_notes WHERE owner_id=?").param(student).update();
            db.sql("DELETE FROM students WHERE id=?").param(student).update();
        }
        published.clear();
        students.clear();
    }
}
