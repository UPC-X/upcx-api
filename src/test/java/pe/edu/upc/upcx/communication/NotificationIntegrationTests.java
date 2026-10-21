package pe.edu.upc.upcx.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.edu.upc.upcx.testing.SyntheticTrades.terms;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.testing.SyntheticImages;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceCommandService;
import pe.edu.upc.upcx.transactions.application.internal.ReviewCommandService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;

/** Domain actions and inbox badges share the same committed facts, and a student controls only their own inbox. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
@Transactional
class NotificationIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired ReviewCommandService reviews;
    @Autowired PaymentEvidenceCommandService evidences;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean OtpMailer mail;
    MockMvc mvc;
    SyntheticTrades trades;
    UUID seller, buyer, outsider, listing, conversation;
    String sellerToken, buyerToken, outsiderToken;

    @BeforeEach
    void createSyntheticConversation() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); buyer = trades.student(); outsider = trades.student();
        sellerToken = auth.createSession(seller); buyerToken = auth.createSession(buyer); outsiderToken = auth.createSession(outsider);
        listing = trades.listing(seller, false);
        conversation = trades.conversation(buyer, listing);
    }

    @Test
    void proposalRevisionAgreementAndCancellationNotifyTheCounterpartOnce() throws Exception {
        deals.propose(buyer, conversation, terms("Biblioteca"));
        mvc.perform(as(get("/api/me/notifications"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1"))
            .andExpect(jsonPath("$[0].kind").value("deal_proposed"))
            .andExpect(jsonPath("$[0].actor_id").value(buyer.toString()))
            .andExpect(jsonPath("$[0].actor_name").value("Estudiante sintético"))
            .andExpect(jsonPath("$[0].conversation_id").value(conversation.toString()))
            .andExpect(jsonPath("$[0].listing_title").value("Calculadora sintética"))
            .andExpect(jsonPath("$[0].read_at").isEmpty());
        assertThat(kinds(buyer)).isEmpty();
        deals.revise(seller, conversation, null, terms("Patio"));
        deals.accept(buyer, conversation, null, 2);
        deals.cancel(seller, conversation, null, "Cambio de horario sintético");
        deals.cancel(seller, conversation, null, "Reintento");
        assertThat(kinds(buyer)).containsExactly("deal_revised", "deal_cancelled");
        assertThat(kinds(seller)).containsExactly("deal_proposed", "deal_agreed");
        assertThat(kinds(outsider)).isEmpty();
    }

    @Test
    void completionAndReviewNotifyOnlyAfterTheirDomainTransition() {
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.accept(seller, conversation, null, 1);
        deals.confirm(buyer, conversation, null);
        assertThat(kinds(seller)).doesNotContain("deal_completed");
        deals.confirm(seller, conversation, null);
        reviews.review(buyer, conversation, null, 5, null);
        assertThat(kinds(buyer)).containsExactly("deal_agreed", "deal_completed");
        assertThat(kinds(seller)).containsExactly("deal_proposed", "review_received");
    }

    @Test
    void noShowNotifiesTheOtherParticipantAndKeepsTheDeclarationInHistory() {
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.accept(seller, conversation, null, 1);
        db.sql("UPDATE deals SET meeting_at=clock_timestamp()-interval '20 minutes' WHERE conversation_id=?").param(conversation).update();
        deals.reportNoShow(seller, conversation, null);
        assertThat(kinds(buyer)).containsExactly("deal_agreed", "deal_no_show");
        assertThat(kinds(seller)).containsExactly("deal_proposed");
    }

    @Test
    void receiptDisputeCorrectionAndReceiptAcceptanceNotifyTheirCounterparts() throws Exception {
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.accept(seller, conversation, null, 1);
        var file = new MockMultipartFile("file", "synthetic-receipt.png", "image/png", SyntheticImages.encoded("png"));
        var receipt = evidences.upload(buyer, conversation, null, null, PaymentDetails.of("yape", "60.00", "1234"), file);
        mvc.perform(as(post("/api/payment-evidences/" + receipt + "/disputed"), outsiderToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Consulta ajena\"}")).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/payment-evidences/" + receipt + "/disputed"), sellerToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"No coincide el importe sintético\"}")).andExpect(status().isOk());
        var corrected = evidences.upload(buyer, conversation, null, receipt, PaymentDetails.of("yape", "60.00", "5678"), file);
        mvc.perform(as(post("/api/payment-evidences/" + corrected + "/received"), sellerToken)).andExpect(status().isOk());
        mvc.perform(as(post("/api/payment-evidences/" + corrected + "/received"), sellerToken)).andExpect(status().isConflict());
        assertThat(kinds(seller)).containsExactly("deal_proposed", "payment_evidence_sent", "payment_evidence_sent");
        assertThat(kinds(buyer)).containsExactly("deal_agreed", "payment_evidence_disputed", "payment_evidence_received");
        assertThat(kinds(outsider)).isEmpty();
    }

    @Test
    void paginationAndReadingUseExactTotalsAndCannotModifyAnotherInbox() throws Exception {
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.revise(buyer, conversation, null, terms("Patio"));
        var ids = db.sql("SELECT id FROM notifications WHERE recipient_id=? ORDER BY created_at,id").param(seller).query(UUID.class).list();
        mvc.perform(as(get("/api/me/notifications?limit=1&offset=1&unread=true"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"))
            .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(post("/api/me/notifications/read"), outsiderToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"ids\":[\"" + ids.get(0) + "\"]}" )).andExpect(status().isOk());
        assertThat(readCount(seller)).isZero();
        mvc.perform(as(post("/api/me/notifications/read"), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"ids\":[\"" + ids.get(0) + "\"]}" )).andExpect(status().isOk());
        var firstRead = db.sql("SELECT read_at FROM notifications WHERE id=?").param(ids.get(0)).query().singleRow().get("read_at");
        mvc.perform(as(post("/api/me/notifications/read"), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"ids\":[\"" + ids.get(0) + "\"]}" )).andExpect(status().isOk());
        assertThat(db.sql("SELECT read_at FROM notifications WHERE id=?").param(ids.get(0)).query().singleRow().get("read_at")).isEqualTo(firstRead);
        mvc.perform(as(post("/api/me/notifications/read"), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"ids\":[]}")).andExpect(status().isOk());
        assertThat(readCount(seller)).isEqualTo(1);
        mvc.perform(as(get("/api/me/notifications?unread=true&offset=20"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
            .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(post("/api/me/notifications/read"), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{}")).andExpect(status().isOk());
        assertThat(readCount(seller)).isEqualTo(2);
        mvc.perform(as(get("/api/me/summary"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.unread_notifications").value(0));
    }

    @Test
    void summaryCountsAllUnreadThreadsAndMessagesWithoutGeneratingChatNotifications() throws Exception {
        var second = trades.conversation(buyer, trades.listing(seller, true));
        conversations.post(buyer, conversation, "Primer mensaje sintético");
        conversations.post(buyer, conversation, "Segundo mensaje sintético");
        conversations.post(buyer, second, "Otro hilo sintético");
        conversations.post(seller, second, "Respuesta propia sintética");
        mvc.perform(as(get("/api/conversations?limit=1&unread=true"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"));
        mvc.perform(as(get("/api/me/summary"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.unread_notifications").value(0))
            .andExpect(jsonPath("$.unread_conversations").value(2))
            .andExpect(jsonPath("$.unread_messages").value(3));
        conversations.markRead(seller, conversation);
        mvc.perform(as(get("/api/me/summary"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.unread_conversations").value(1))
            .andExpect(jsonPath("$.unread_messages").value(1));
        assertThat(kinds(seller)).isEmpty();
        mvc.perform(get("/api/me/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/me/notifications?limit=0"), sellerToken)).andExpect(status().isBadRequest());
    }

    @Test
    void rollingBackAnActionAlsoRollsBackItsNotification() {
        var nested = new TransactionTemplate(transactions);
        nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        nested.executeWithoutResult(status -> {
            deals.propose(buyer, conversation, terms("Biblioteca"));
            assertThat(kinds(seller)).containsExactly("deal_proposed");
            status.setRollbackOnly();
        });
        assertThat(kinds(seller)).isEmpty();
        assertThat(db.sql("SELECT count(*) FROM deals WHERE conversation_id=?").param(conversation).query(Integer.class).single()).isZero();
    }

    private List<String> kinds(UUID recipient) {
        return db.sql("SELECT kind FROM notifications WHERE recipient_id=? ORDER BY created_at,id").param(recipient).query(String.class).list();
    }

    private int readCount(UUID recipient) {
        return db.sql("SELECT count(*) FROM notifications WHERE recipient_id=? AND read_at IS NOT NULL").param(recipient).query(Integer.class).single();
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
