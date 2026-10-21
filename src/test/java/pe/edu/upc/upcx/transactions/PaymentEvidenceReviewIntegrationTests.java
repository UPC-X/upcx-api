package pe.edu.upc.upcx.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pe.edu.upc.upcx.testing.SyntheticTrades.terms;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.testing.SyntheticImages;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceCommandService;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceQueryService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;

/** The payer declares the transfer, the receiver answers once, and a correction keeps the receipt it corrects. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class PaymentEvidenceReviewIntegrationTests {
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired PaymentEvidenceCommandService commands;
    @Autowired PaymentEvidenceQueryService queries;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcClient db;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    ExecutorService workers;
    TransactionTemplate tx;
    UUID seller, buyer, outsider;

    @BeforeEach
    void createParticipants() {
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        workers = Executors.newFixedThreadPool(2);
        tx = new TransactionTemplate(transactions);
        seller = trades.student(); buyer = trades.student(); outsider = trades.student();
    }

    @AfterEach
    void removeSyntheticData() throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        trades.clean();
    }

    @Test
    void aReceiptKeepsWhatThePayerDeclaredAndTheAnswerOfTheReceiver() throws Exception {
        var conversation = agreed(false);
        var receipt = upload(conversation, buyer, PaymentDetails.of("yape", "40.00", "4821"), null);
        assertThat(queries.metadata(receipt)).containsEntry("status", "sent").containsEntry("method", "yape").containsEntry("reference", "4821")
            .containsEntry("reviewed_by", null).containsEntry("replaced_by", null);
        assertThat(queries.metadata(receipt).get("amount")).isEqualTo(new BigDecimal("40.00"));

        assertRejected(() -> commands.review(buyer, receipt, true, null), DomainException.Kind.FORBIDDEN, "evidence.own");
        assertRejected(() -> commands.review(outsider, receipt, true, null), DomainException.Kind.FORBIDDEN, "access.not_yours");
        commands.review(seller, receipt, false, "No veo el abono en mi cuenta");
        assertThat(queries.metadata(receipt)).containsEntry("status", "disputed").containsEntry("reviewed_by", seller)
            .containsEntry("note", "No veo el abono en mi cuenta");
        assertThat(queries.metadata(receipt).get("reviewed_at")).isNotNull();
        assertRejected(() -> commands.review(seller, receipt, true, null), DomainException.Kind.CONFLICT, "evidence.already_reviewed");
    }

    @Test
    void aCorrectionReplacesTheReceiptOnceAndNeverAfterItWasDeclaredReceived() throws Exception {
        var conversation = agreed(false);
        var receipt = upload(conversation, buyer, PaymentDetails.of("plin", "40.00", null), null);
        assertRejected(() -> upload(conversation, seller, PaymentDetails.of(null, null, null), receipt), DomainException.Kind.INVALID, "evidence.replace_invalid");
        assertRejected(() -> upload(conversation, buyer, PaymentDetails.of(null, null, null), UUID.randomUUID()), DomainException.Kind.INVALID, "evidence.replace_invalid");

        var correction = upload(conversation, buyer, PaymentDetails.of("plin", "40.00", "77"), receipt);
        assertThat(queries.metadata(receipt)).containsEntry("status", "sent").containsEntry("replaced_by", correction);
        assertThat(queries.metadata(correction)).containsEntry("replaces_id", receipt);
        assertRejected(() -> upload(conversation, buyer, PaymentDetails.of(null, null, null), receipt), DomainException.Kind.CONFLICT, "evidence.already_replaced");
        assertRejected(() -> commands.review(seller, receipt, true, null), DomainException.Kind.CONFLICT, "evidence.already_replaced");

        commands.review(seller, correction, true, null);
        assertRejected(() -> upload(conversation, buyer, PaymentDetails.of(null, null, null), correction), DomainException.Kind.CONFLICT, "evidence.already_received");
        assertThat(queries.list(buyer, conversation)).extracting(row -> row.get("id")).containsExactly(receipt, correction);
    }

    @Test
    void anAnswerAndACorrectionRacingForOneReceiptLeaveOnlyOneOfThem() throws Exception {
        var conversation = agreed(false);
        var receipt = upload(conversation, buyer, PaymentDetails.of("yape", "40.00", null), null);
        var application = "synthetic-receipt-" + UUID.randomUUID();
        var steps = new ArrayList<Future<String>>();

        tx.executeWithoutResult(status -> {
            db.sql("SELECT id FROM payment_evidences WHERE id=? FOR UPDATE").param(receipt).query().singleRow();
            steps.add(trades.racing(workers, tx, application, () -> { commands.review(seller, receipt, true, null); return "answered"; }));
            steps.add(trades.racing(workers, tx, application, () -> { upload(conversation, buyer, PaymentDetails.of(null, null, null), receipt); return "corrected"; }));
            trades.waitForBlocked(application, 2);
        });

        var done = new ArrayList<String>();
        var refused = new ArrayList<String>();
        for (var step : steps) {
            try {
                done.add(step.get(15, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                refused.add(((DomainException) e.getCause()).code());
            }
        }
        assertThat(done).hasSize(1);
        assertThat(refused).singleElement().isEqualTo(done.get(0).equals("answered") ? "evidence.already_received" : "evidence.already_replaced");
        var stored = queries.metadata(receipt);
        assertThat(stored.get("status").equals("received")).isNotEqualTo(stored.get("replaced_by") != null);
    }

    @Test
    void receiptsBelongToTheDealTheyNameAndNeedAnAgreedOne() throws Exception {
        var listing = trades.listing(seller, true);
        var conversation = trades.conversation(buyer, listing);
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var first = currentDeal(conversation);
        assertRejected(() -> upload(conversation, buyer, PaymentDetails.of(null, null, null), null), DomainException.Kind.CONFLICT, "evidence.deal_not_agreed");
        deals.accept(seller, conversation, first, null);
        // A continuous offer is never reserved, yet its agreed deals take receipts.
        var receipt = upload(conversation, buyer, PaymentDetails.of(null, null, null), null);
        deals.confirm(buyer, conversation, first);
        deals.confirm(seller, conversation, first);
        deals.propose(buyer, conversation, terms("Patio"));
        assertRejected(() -> upload(conversation, null, buyer, PaymentDetails.of(null, null, null), null), DomainException.Kind.CONFLICT, "deal.id_required");
        assertRejected(() -> upload(conversation, first, buyer, PaymentDetails.of(null, null, null), null), DomainException.Kind.CONFLICT, "evidence.deal_not_agreed");

        // Answering stays possible once the deal is over: it is only what the receiver declares.
        commands.review(seller, receipt, true, null);
        assertThat(queries.metadata(receipt)).containsEntry("status", "received").containsEntry("deal_id", first);
    }

    private UUID agreed(boolean continuous) {
        var conversation = trades.conversation(buyer, trades.listing(seller, continuous));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.accept(seller, conversation, currentDeal(conversation), null);
        return conversation;
    }

    private UUID upload(UUID conversation, UUID author, PaymentDetails details, UUID replaces) throws Exception {
        return upload(conversation, currentDeal(conversation), author, details, replaces);
    }

    private UUID upload(UUID conversation, UUID deal, UUID author, PaymentDetails details, UUID replaces) throws Exception {
        var file = new MockMultipartFile("file", "comprobante.png", "image/png", SyntheticImages.encoded("png"));
        return commands.upload(author, conversation, deal, replaces, details, file);
    }

    private UUID currentDeal(UUID conversation) {
        return db.sql("SELECT id FROM deals WHERE conversation_id=? ORDER BY created_at DESC,id DESC LIMIT 1").param(conversation).query(UUID.class).single();
    }

    private static void assertRejected(Executable step, DomainException.Kind kind, String code) {
        assertThatThrownBy(step::execute).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.kind()).isEqualTo(kind);
            assertThat(error.code()).isEqualTo(code);
        });
    }
}
