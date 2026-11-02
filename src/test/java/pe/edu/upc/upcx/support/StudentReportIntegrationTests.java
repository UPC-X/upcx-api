package pe.edu.upc.upcx.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.support.application.internal.ReportCommandService;
import pe.edu.upc.upcx.support.application.internal.StudentReportCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** Reports about people stay private to the reporter, point only at what they could read, and reach the team once stored. */
@SpringBootTest(properties = {"upcx.mail-provider=smtp", "upcx.moderation-email=moderation@example.test"})
class StudentReportIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired ReportCommandService listingReports;
    @Autowired StudentReportCommandService reports;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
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

    @AfterEach
    void removeSyntheticData() {
        db.sql("DELETE FROM reports WHERE listing_id=?").param(listing).update();
        trades.clean();
    }

    @Test
    void aReportAboutAMessageReturnsAPrivateReceiptAndNamesNoOneToTheTeam() throws Exception {
        var message = sentBy(buyerToken);
        report(sellerToken, buyer, """
            {"reason":"harassment","detail":"  Detalle sintético  ","conversationId":"%s","messageId":"%s"}""".formatted(conversation, message))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").isString())
            .andExpect(jsonPath("$.reported_id").value(buyer.toString()))
            .andExpect(jsonPath("$.conversation_id").value(conversation.toString()))
            .andExpect(jsonPath("$.message_id").value(message.toString()))
            .andExpect(jsonPath("$.reason").value("harassment")).andExpect(jsonPath("$.detail").value("Detalle sintético"))
            .andExpect(jsonPath("$.status").value("open")).andExpect(jsonPath("$.reporter_id").doesNotExist());

        var text = ArgumentCaptor.forClass(String.class);
        verify(mail).deliver(anyString(), eq("moderation@example.test"), anyString(), text.capture());
        assertThat(text.getValue()).contains("harassment").doesNotContain("Detalle sintético", "synthetic-trade", seller.toString(), buyer.toString());
    }

    @Test
    void aReportPointsOnlyAtAConversationAndMessageTheReporterCouldRead() throws Exception {
        var fromBuyer = sentBy(buyerToken);
        var fromSeller = sentBy(sellerToken);
        // Someone else's conversation.
        report(outsiderToken, buyer, "{\"reason\":\"spam\",\"conversationId\":\"" + conversation + "\"}").andExpect(status().isForbidden());
        // Someone who does not take part in the shared conversation.
        report(sellerToken, outsider, "{\"reason\":\"spam\",\"conversationId\":\"" + conversation + "\"}").andExpect(status().isNotFound());
        // A message the reported person did not send.
        report(sellerToken, buyer, "{\"reason\":\"spam\",\"conversationId\":\"%s\",\"messageId\":\"%s\"}".formatted(conversation, fromSeller)).andExpect(status().isNotFound());
        report(sellerToken, buyer, "{\"reason\":\"spam\",\"conversationId\":\"%s\",\"messageId\":\"%s\"}".formatted(conversation, UUID.randomUUID())).andExpect(status().isNotFound());
        // A message without its conversation.
        report(sellerToken, buyer, "{\"reason\":\"spam\",\"messageId\":\"" + fromBuyer + "\"}").andExpect(status().isBadRequest());
        report(sellerToken, UUID.randomUUID(), "{\"reason\":\"spam\"}").andExpect(status().isNotFound());
        assertThat(count()).isZero();
        verify(mail, never()).deliver(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void reportingRequiresASessionAnotherPersonAndAValidReason() throws Exception {
        mvc.perform(post("/api/students/" + buyer + "/reports").header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"other\"}")).andExpect(status().isUnauthorized());
        report(sellerToken, seller, "{\"reason\":\"other\"}").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("report.self"));
        for (var body : new String[]{"{}", "{\"reason\":\"\"}", "{\"reason\":\"misleading\"}", "{\"reason\":\"other\",\"detail\":\"" + "x".repeat(1001) + "\"}"}) {
            report(sellerToken, buyer, body).andExpect(status().isBadRequest());
        }
        assertThat(count()).isZero();
    }

    @Test
    void oneOpenReportPerPersonAllowsAnotherAfterItCloses() throws Exception {
        report(sellerToken, buyer, "{\"reason\":\"other\"}").andExpect(status().isOk()).andExpect(jsonPath("$.detail").isEmpty());
        report(sellerToken, buyer, "{\"reason\":\"spam\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("student_report.already_open"));
        db.sql("UPDATE student_reports SET status='reviewing' WHERE reporter_id=?").param(seller).update();
        report(sellerToken, buyer, "{\"reason\":\"spam\"}").andExpect(status().isConflict());
        report(outsiderToken, buyer, "{\"reason\":\"spam\"}").andExpect(status().isOk());
        report(sellerToken, outsider, "{\"reason\":\"spam\"}").andExpect(status().isOk());
        db.sql("UPDATE student_reports SET status='closed' WHERE reporter_id=? AND reported_id=?").params(seller, buyer).update();
        report(sellerToken, buyer, "{\"reason\":\"fraud\"}").andExpect(status().isOk());
    }

    @Test
    void simultaneousDuplicateReportsCreateOneReceipt() throws Exception {
        var gate = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> { gate.await(); return report(sellerToken, buyer, "{\"reason\":\"other\"}").andReturn().getResponse().getStatus(); });
            var second = workers.submit(() -> { gate.await(); return report(sellerToken, buyer, "{\"reason\":\"other\"}").andReturn().getResponse().getStatus(); });
            gate.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            assertThat(count()).isEqualTo(1);
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void aNoticeThatFailsDoesNotFailTheStoredReport() throws Exception {
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "mail.unavailable"))
            .when(mail).deliver(any(), any(), any(), any());
        report(sellerToken, buyer, "{\"reason\":\"threats\"}").andExpect(status().isOk());
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void aReportRolledBackNeverReachesTheTeam() {
        new TransactionTemplate(transactions).executeWithoutResult(state -> {
            reports.create(seller, buyer, "other", null, null, null);
            state.setRollbackOnly();
        });
        assertThat(count()).isZero();
        verify(mail, never()).deliver(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aReportAboutAListingAlsoReachesTheTeamOnce() {
        clearInvocations(mail);
        listingReports.create(outsider, listing, "misleading", "Detalle sintético del aviso");
        var text = ArgumentCaptor.forClass(String.class);
        verify(mail).deliver(anyString(), eq("moderation@example.test"), anyString(), text.capture());
        assertThat(text.getValue()).contains("aviso", "misleading").doesNotContain("Detalle sintético");
    }

    private UUID sentBy(String token) throws Exception {
        var response = mvc.perform(as(post("/api/conversations/" + conversation + "/messages"), token).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"Mensaje sintético\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.<String>read(response, "$.messages[-1].id"));
    }

    private ResultActions report(String token, UUID target, String json) throws Exception {
        return mvc.perform(as(post("/api/students/" + target + "/reports"), token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private int count() {
        return db.sql("SELECT count(*) FROM student_reports WHERE reporter_id IN (?,?,?)").params(seller, buyer, outsider).query(Integer.class).single();
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
