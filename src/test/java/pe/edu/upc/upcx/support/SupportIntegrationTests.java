package pe.edu.upc.upcx.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.support.application.internal.ReportCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** Support receipts are private, duplicate reports serialize, and review flags apply no automatic sanction. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class SupportIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired ReportCommandService reports;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID seller, reporter, outsider, listing;
    String sellerToken, reporterToken, outsiderToken;

    @BeforeEach
    void createSyntheticListing() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); reporter = trades.student(); outsider = trades.student();
        sellerToken = auth.createSession(seller); reporterToken = auth.createSession(reporter); outsiderToken = auth.createSession(outsider);
        listing = trades.listing(seller, false);
    }

    @AfterEach
    void removeSyntheticData() { trades.clean(); }

    @Test
    void reportMarksTheListingForTheOwnerAndDoesNotChangeAvailability() throws Exception {
        report(reporterToken, listing, "{\"reason\":\"misleading\",\"detail\":\"  Descripción sintética  \"}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").isString())
            .andExpect(jsonPath("$.listing_id").value(listing.toString()))
            .andExpect(jsonPath("$.reason").value("misleading"))
            .andExpect(jsonPath("$.detail").value("Descripción sintética"))
            .andExpect(jsonPath("$.status").value("open"))
            .andExpect(jsonPath("$.reporter_id").doesNotExist());
        mvc.perform(as(get("/api/listings/" + listing), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.under_review").value(true)).andExpect(jsonPath("$.status").value("available"));
        mvc.perform(as(get("/api/me/listings"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].under_review").value(true));
        mvc.perform(as(get("/api/listings?seller_id=" + seller), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].under_review").value(true));
        for (var token : new String[]{reporterToken, outsiderToken}) {
            mvc.perform(as(get("/api/listings/" + listing), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.under_review").doesNotExist());
            mvc.perform(as(get("/api/listings?seller_id=" + seller), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].under_review").doesNotExist());
        }
        listings.favorite(reporter, listing);
        mvc.perform(as(get("/api/me/favorites"), reporterToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].under_review").doesNotExist());
        conversations.contact(reporter, listing);
    }

    @Test
    void reportingRequiresSessionANonOwnerAVisibleListingAndAValidReason() throws Exception {
        mvc.perform(post(reportPath(listing)).header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"other\"}")).andExpect(status().isUnauthorized());
        report(sellerToken, listing, "{\"reason\":\"other\"}").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("report.own"));
        for (var body : new String[]{"{}", "{\"reason\":\"\"}", "{\"reason\":\"invalid\"}",
            "{\"reason\":\"other\",\"detail\":\"" + "x".repeat(1001) + "\"}"}) {
            report(reporterToken, listing, body).andExpect(status().isBadRequest());
        }
        listings.withdraw(seller, listing);
        report(reporterToken, listing, "{\"reason\":\"other\"}").andExpect(status().isNotFound());
        report(reporterToken, UUID.randomUUID(), "{\"reason\":\"other\"}").andExpect(status().isNotFound());
        assertThat(reportCount()).isZero();
    }

    @Test
    void oneOpenReportPerStudentAndListingAllowsAnotherStudentAndAReportAfterClosure() throws Exception {
        report(reporterToken, listing, "{\"reason\":\"offensive\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.detail").isEmpty());
        report(reporterToken, listing, "{\"reason\":\"other\"}").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("report.already_open"));
        db.sql("UPDATE reports SET status='reviewing' WHERE listing_id=? AND reporter_id=?").params(listing, reporter).update();
        report(reporterToken, listing, "{\"reason\":\"other\"}").andExpect(status().isConflict());
        report(outsiderToken, listing, "{\"reason\":\"prohibited_item\"}").andExpect(status().isOk());
        db.sql("UPDATE reports SET status='closed' WHERE listing_id=? AND reporter_id=?").params(listing, reporter).update();
        report(reporterToken, listing, "{\"reason\":\"suspected_fraud\"}").andExpect(status().isOk());
        assertThat(reportCount()).isEqualTo(3);
    }

    @Test
    void simultaneousDuplicateReportsCreateOneReceipt() throws Exception {
        var gate = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> { gate.await(); return report(reporterToken, listing, "{\"reason\":\"other\"}").andReturn().getResponse().getStatus(); });
            var second = workers.submit(() -> { gate.await(); return report(reporterToken, listing, "{\"reason\":\"other\"}").andReturn().getResponse().getStatus(); });
            gate.countDown();
            assertThat(java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            assertThat(reportCount()).isEqualTo(1);
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void aRolledBackReportDoesNotLeaveAReviewFlagBehind() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            reports.create(reporter, listing, "other", "Caso sintético revertido");
            assertThat(reportCount()).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(reportCount()).isZero();
        assertThat(db.sql("SELECT under_review FROM listings WHERE id=?").param(listing).query(Boolean.class).single()).isFalse();
    }

    @Test
    void supportReturnsPrivateReceiptsAndExactPageTotals() throws Exception {
        for (var number = 1; number <= 3; number++) {
            support(reporterToken, "Consulta sintética " + number, "Detalle de prueba").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isString()).andExpect(jsonPath("$.status").value("open"))
                .andExpect(jsonPath("$.student_id").doesNotExist());
        }
        support(outsiderToken, "Consulta de otro estudiante", "Dato sintético").andExpect(status().isOk());
        mvc.perform(as(get("/api/me/support?limit=1&offset=1"), reporterToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "3")).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].subject").value("Consulta sintética 2"));
        mvc.perform(as(get("/api/me/support?offset=10"), reporterToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "3")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(get("/api/me/support"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "0"));
        mvc.perform(get("/api/me/support")).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/me/support?limit=101"), reporterToken)).andExpect(status().isBadRequest());
    }

    @Test
    void supportValidatesFieldsAndRequiresAnAuthenticatedStudent() throws Exception {
        mvc.perform(post("/api/support").header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
            .content("{\"subject\":\"Consulta\",\"body\":\"Detalle\"}")).andExpect(status().isUnauthorized());
        for (var subject : new String[]{"", "  ", "x".repeat(101)}) support(reporterToken, subject, "Detalle").andExpect(status().isBadRequest());
        for (var body : new String[]{"", "  ", "x".repeat(2001)}) support(reporterToken, "Asunto", body).andExpect(status().isBadRequest());
        support(reporterToken, "x".repeat(100), "x".repeat(2000)).andExpect(status().isOk());
    }

    @Test
    void studentLimitsShareASessionIndependentBudgetAndNeverBlockReadOperations() throws Exception {
        for (var attempt = 0; attempt < 5; attempt++) support(reporterToken, "Consulta sintética", "Detalle sintético").andExpect(status().isOk());
        var anotherSession = auth.createSession(reporter);
        support(anotherSession, "Otra consulta", "Mismo estudiante").andExpect(status().isTooManyRequests())
            .andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.code").value("request.rate_limited"));
        support(outsiderToken, "Otro estudiante", "Presupuesto independiente").andExpect(status().isOk());
        report(reporterToken, listing, "{\"reason\":\"other\"}").andExpect(status().isOk());
        mvc.perform(as(get("/api/me/support"), anotherSession)).andExpect(status().isOk());
        mvc.perform(as(get("/api/me/summary"), anotherSession)).andExpect(status().isOk());
        mvc.perform(as(post("/api/me/notifications/read"), anotherSession)).andExpect(status().isOk());
    }

    private ResultActions report(String token, UUID target, String json) throws Exception {
        return mvc.perform(as(post(reportPath(target)), token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions support(String token, String subject, String body) throws Exception {
        return mvc.perform(as(post("/api/support"), token).contentType(MediaType.APPLICATION_JSON)
            .content("{\"subject\":\"" + subject + "\",\"body\":\"" + body + "\"}"));
    }

    private String reportPath(UUID target) { return "/api/listings/" + target + "/reports"; }
    private int reportCount() { return db.sql("SELECT count(*) FROM reports WHERE listing_id=?").param(listing).query(Integer.class).single(); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
