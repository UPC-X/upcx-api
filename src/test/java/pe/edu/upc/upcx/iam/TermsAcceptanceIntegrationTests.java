package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.CurrentTerms;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** What binds a student or reaches someone else waits for the current terms; closing, reporting and leaving do not. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class TermsAcceptanceIntegrationTests {
    private static final String PASSWORD = "Synthetic-test-password-2026!";
    private static final String OLD_VERSION = "2000-01";
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID seller, newcomer, listing, conversation;
    String sellerToken, newcomerToken;
    final List<String> signups = new ArrayList<>();

    @BeforeEach
    void createSyntheticConversation() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); newcomer = trades.student();
        db.sql("DELETE FROM terms_acceptances WHERE student_id=?").param(newcomer).update();
        sellerToken = auth.createSession(seller); newcomerToken = auth.createSession(newcomer);
        listing = trades.listing(seller, false);
        conversation = trades.conversation(newcomer, listing);
    }

    @AfterEach
    void removeSyntheticData() {
        db.sql("DELETE FROM challenges WHERE student_id IN (?,?)").params(seller, newcomer).update();
        db.sql("DELETE FROM reports WHERE listing_id=?").param(listing).update();
        for (var email : signups) {
            db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM students WHERE email=?").param(email).update();
        }
        trades.clean();
    }

    @Test
    void theProfileSaysWhichTermsAreCurrentAndWhetherTheyWereAccepted() throws Exception {
        me(newcomerToken).andExpect(jsonPath("$.terms_version").value(CurrentTerms.VERSION)).andExpect(jsonPath("$.terms_accepted").value(false));
        me(sellerToken).andExpect(jsonPath("$.terms_version").value(CurrentTerms.VERSION)).andExpect(jsonPath("$.terms_accepted").value(true));
        mvc.perform(json(put("/api/me/profile"), newcomerToken, "{\"name\":\"Estudiante sintético\",\"language\":\"es\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.terms_version").value(CurrentTerms.VERSION)).andExpect(jsonPath("$.terms_accepted").value(false));
    }

    @Test
    void whatBindsTheStudentOrReachesSomeoneElseWaitsForTheTerms() throws Exception {
        var item = """
            {"title":"Aviso sintético","description":"Solo prueba","price":10,"campus":"Monterrico","category":"Otros","condition":"Usado","imageId":"%s"}""".formatted(UUID.randomUUID());
        var proposal = proposal();
        var thread = "/api/conversations/" + conversation;
        var gated = List.of(
            json(post("/api/listings"), newcomerToken, item),
            json(put("/api/listings/" + listing), newcomerToken, item),
            as(post("/api/listings/" + listing + "/contact"), newcomerToken),
            json(post(thread + "/messages"), newcomerToken, "{\"content\":\"Mensaje sintético\"}"),
            json(post(thread + "/deal"), newcomerToken, proposal),
            json(put(thread + "/deal"), newcomerToken, proposal),
            json(post(thread + "/deal/accept"), newcomerToken, "{}"),
            json(post(thread + "/reviews"), newcomerToken, "{\"rating\":5,\"comment\":\"Reseña sintética\"}"));
        for (var request : gated) {
            mvc.perform(request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("terms.acceptance_required"))
                .andExpect(jsonPath("$.message").value("Acepta los términos de uso vigentes para continuar."));
        }
        assertThat(db.sql("SELECT count(*) FROM messages WHERE conversation_id=?").param(conversation).query(Integer.class).single()).isZero();
    }

    @Test
    void readingClosingWhatIsOpenReportingAndLeavingDoNotWait() throws Exception {
        var thread = "/api/conversations/" + conversation;
        mvc.perform(json(post(thread + "/deal"), sellerToken, proposal())).andExpect(status().isOk());

        mvc.perform(as(get("/api/listings"), newcomerToken)).andExpect(status().isOk());
        mvc.perform(as(get(thread), newcomerToken)).andExpect(status().isOk());
        mvc.perform(json(post(thread + "/deal/cancel"), newcomerToken, "{}")).andExpect(status().isOk());
        mvc.perform(as(post("/api/students/" + seller + "/block"), newcomerToken)).andExpect(status().isOk());
        mvc.perform(as(delete("/api/students/" + seller + "/block"), newcomerToken)).andExpect(status().isOk());
        mvc.perform(json(post("/api/students/" + seller + "/reports"), newcomerToken, "{\"reason\":\"other\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/listings/" + listing + "/reports"), newcomerToken, "{\"reason\":\"other\"}")).andExpect(status().isOk());
        mvc.perform(as(post("/api/me/deletion/code"), newcomerToken)).andExpect(status().isOk());
    }

    @Test
    void acceptingOpensTheGateAndKeepsTheFirstMoment() throws Exception {
        accept(newcomerToken, OLD_VERSION).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("terms.version_outdated"));
        accept(newcomerToken, "").andExpect(status().isBadRequest());
        accept(newcomerToken, "x".repeat(21)).andExpect(status().isBadRequest());
        me(newcomerToken).andExpect(jsonPath("$.terms_accepted").value(false));
        assertThat(acceptances(newcomer)).isZero();

        accept(newcomerToken, CurrentTerms.VERSION).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Términos aceptados."));
        me(newcomerToken).andExpect(jsonPath("$.terms_accepted").value(true));
        mvc.perform(json(post("/api/conversations/" + conversation + "/messages"), newcomerToken, "{\"content\":\"Mensaje sintético\"}")).andExpect(status().isOk());

        db.sql("UPDATE terms_acceptances SET accepted_at='2026-01-02T03:04:05Z' WHERE student_id=?").param(newcomer).update();
        accept(newcomerToken, CurrentTerms.VERSION).andExpect(status().isOk());
        assertThat(acceptances(newcomer)).isEqualTo(1);
        assertThat(db.sql("SELECT accepted_at FROM terms_acceptances WHERE student_id=?").param(newcomer).query(OffsetDateTime.class).single().toInstant())
            .isEqualTo("2026-01-02T03:04:05Z");
    }

    @Test
    void acceptingTakesASessionAndTheClientHeader() throws Exception {
        var body = "{\"version\":\"" + CurrentTerms.VERSION + "\"}";
        mvc.perform(post("/api/me/terms").header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/me/terms").header("Authorization", "Bearer " + newcomerToken).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        assertThat(acceptances(newcomer)).isZero();
    }

    @Test
    void aNewVersionAsksAgainWhateverWasAcceptedBefore() throws Exception {
        db.sql("INSERT INTO terms_acceptances(student_id,version) VALUES (?,?)").params(newcomer, OLD_VERSION).update();
        me(newcomerToken).andExpect(jsonPath("$.terms_accepted").value(false));
        mvc.perform(as(post("/api/listings/" + listing + "/contact"), newcomerToken)).andExpect(status().isForbidden());
    }

    @Test
    void aSignUpCarriesWhatItAcceptedAndItCountsOnlyOnceTheMailboxIsProven() throws Exception {
        var email = address();
        var challenge = register(email, CurrentTerms.VERSION);
        var student = idOf(email);
        assertThat(acceptances(student)).isZero();

        // A new code for the same sign-up keeps what it accepted.
        db.sql("UPDATE challenges SET created_at=now() - interval '2 minutes' WHERE student_id=?").param(student).update();
        var again = auth.request(email, ChallengePurpose.VERIFY, challenge);

        auth.verify(again, codeSentTo(email, "verify"), ChallengePurpose.VERIFY, null);
        assertThat(acceptances(student)).isEqualTo(1);
        me(auth.createSession(student)).andExpect(jsonPath("$.terms_accepted").value(true));
    }

    @Test
    void aSignUpWithoutTheCurrentVersionStillHasToAccept() throws Exception {
        for (var version : new String[]{null, OLD_VERSION}) {
            var email = address();
            var challenge = register(email, version);
            auth.verify(challenge, codeSentTo(email, "verify"), ChallengePurpose.VERIFY, null);
            var student = idOf(email);
            assertThat(acceptances(student)).isZero();
            me(auth.createSession(student)).andExpect(jsonPath("$.terms_accepted").value(false));
        }
    }

    @Test
    void someoneElsesSignUpNeverAcceptsForTheOwnerOfTheMailbox() throws Exception {
        var email = address();
        register(email, CurrentTerms.VERSION);
        var student = idOf(email);
        db.sql("UPDATE challenges SET created_at=now() - interval '2 minutes' WHERE student_id=?").param(student).update();

        var recovery = auth.request(email, ChallengePurpose.RESET);
        auth.verify(recovery, codeSentTo(email, "reset"), ChallengePurpose.RESET, PASSWORD + "-owner");
        var token = auth.login(email, PASSWORD + "-owner");

        assertThat(acceptances(student)).isZero();
        me(token).andExpect(jsonPath("$.terms_accepted").value(false));
    }

    private UUID register(String email, String version) throws Exception {
        signups.add(email);
        var terms = version == null ? "" : ",\"termsVersion\":\"" + version + "\"";
        var response = mvc.perform(post("/api/auth/register").header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"name\":\"Estudiante sintético\",\"password\":\"" + PASSWORD + "\"" + terms + "}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.<String>read(response, "$.challengeId"));
    }

    private String codeSentTo(String email, String purpose) {
        var code = ArgumentCaptor.forClass(String.class);
        verify(mail, atLeastOnce()).send(any(), eq(email), eq(purpose), code.capture());
        return code.getValue();
    }

    private static String address() { return "synthetic-terms-" + UUID.randomUUID() + "@upc.edu.pe"; }
    private UUID idOf(String email) { return db.sql("SELECT id FROM students WHERE email=?").param(email).query(UUID.class).single(); }
    private int acceptances(UUID student) { return db.sql("SELECT count(*) FROM terms_acceptances WHERE student_id=?").param(student).query(Integer.class).single(); }
    private ResultActions me(String token) throws Exception { return mvc.perform(as(get("/api/auth/me"), token)).andExpect(status().isOk()); }
    private ResultActions accept(String token, String version) throws Exception {
        return mvc.perform(json(post("/api/me/terms"), token, "{\"version\":\"" + version + "\"}"));
    }
    private static String proposal() {
        return """
            {"price":60.00,"campus":"Monterrico","meetingPoint":"Biblioteca","meetingAt":"%s"}""".formatted(OffsetDateTime.now().plusDays(1));
    }
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String token, String body) {
        return as(request, token).contentType(MediaType.APPLICATION_JSON).content(body);
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
