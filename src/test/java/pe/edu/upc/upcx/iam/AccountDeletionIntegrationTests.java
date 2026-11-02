package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.iam.interfaces.rest.SessionCredentials;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.media.infrastructure.storage.MediaStorage;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.interfaces.acl.OpenDealsAccountClosure;

/** Closing an account takes a code from its mailbox, waits for open deals and leaves the other person's record whole. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class AccountDeletionIntegrationTests {
    private static final String DELETED_NAME = "Cuenta eliminada";
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @MockitoBean OtpMailer mail;
    @MockitoBean MediaStorage storage;
    @MockitoSpyBean OpenDealsAccountClosure openDeals;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID leaving, buyer, listing, conversation;
    String leavingToken, buyerToken, leavingEmail;

    @BeforeEach
    void createSyntheticAccounts() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        leaving = trades.student(); buyer = trades.student();
        leavingToken = auth.createSession(leaving); buyerToken = auth.createSession(buyer);
        leavingEmail = email(leaving);
        listing = trades.listing(leaving, false);
        conversation = trades.conversation(buyer, listing);
    }

    @AfterEach
    void removeSyntheticData() {
        db.sql("DELETE FROM challenges WHERE student_id IN (?,?)").params(leaving, buyer).update();
        db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(leavingEmail).update();
        db.sql("DELETE FROM students WHERE email=? AND id<>?").params(leavingEmail, leaving).update();
        trades.clean();
    }

    @Test
    void closingClearsTheAccountAndTheOtherPersonKeepsTheirRecord() throws Exception {
        db.sql("UPDATE students SET campus='Villa',career='Ingeniería',cycle='7',payment_phone='900000000',password_hash='synthetic' WHERE id=?").param(leaving).update();
        var photo = objectKey(listing);
        var receipt = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key,purpose) VALUES (?,?,'image/png',?,'payment_evidence')")
            .params(receipt, leaving, receipt + ".png").update();
        send(buyerToken, "Hola, ¿sigue disponible?").andExpect(status().isOk());
        send(leavingToken, "Sí, sigue disponible").andExpect(status().isOk());
        var offered = trades.listing(leaving, false);
        var sold = trades.listing(leaving, false);
        var soldThread = trades.conversation(buyer, sold);
        completeSale(soldThread);
        var someoneElses = trades.listing(buyer, false);
        db.sql("INSERT INTO favorites(student_id,listing_id) VALUES (?,?),(?,?)").params(leaving, someoneElses, buyer, offered).update();
        var blocked = trades.student();
        db.sql("INSERT INTO student_blocks(blocker_id,blocked_id) VALUES (?,?),(?,?)").params(leaving, blocked, blocked, leaving).update();
        assertThat(count("notifications WHERE recipient_id=?", leaving)).isPositive();
        var notificationsOfTheOtherPerson = count("notifications WHERE recipient_id=?", buyer);

        closeAccount(leavingToken, leaving).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Tu cuenta fue eliminada."));

        // Nothing identifying is left, and nobody can get back in.
        var row = db.sql("SELECT * FROM students WHERE id=?").param(leaving).query().singleRow();
        assertThat((String) row.get("email")).startsWith("deleted-").endsWith("@upc.edu.pe").doesNotContain(leaving.toString());
        assertThat(row.get("name")).isEqualTo(DELETED_NAME);
        assertThat(row.get("verified")).isEqualTo(false);
        assertThat(row.get("deleted_at")).isNotNull();
        for (var column : new String[]{"password_hash", "campus", "career", "cycle", "payment_phone"}) assertThat(row.get(column)).isNull();
        mvc.perform(as(get("/api/auth/me"), leavingToken)).andExpect(status().isUnauthorized());
        assertThat(count("sessions WHERE student_id=?", leaving)).isZero();
        assertThat(count("challenges WHERE student_id=?", leaving)).isZero();
        assertThat(count("notifications WHERE recipient_id=?", leaving)).isZero();
        assertThat(count("favorites WHERE student_id=?", leaving)).isZero();
        assertThat(count("favorites WHERE listing_id=?", offered)).isZero();
        assertThat(db.sql("SELECT count(*) FROM student_blocks WHERE blocker_id=? OR blocked_id=?").params(leaving, leaving).query(Integer.class).single()).isZero();

        // Photos leave the bucket; a receipt stays, because it also belongs to the other person's deal.
        verify(storage).delete(photo);
        verify(storage, never()).delete(receipt + ".png");

        // Listings on offer leave public view; a sold one stays the buyer's record, without a name.
        assertThat(listingStatus(listing)).isEqualTo("withdrawn");
        assertThat(listingStatus(offered)).isEqualTo("withdrawn");
        mvc.perform(as(get("/api/listings/" + listing), buyerToken)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/listings/" + sold), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("sold")).andExpect(jsonPath("$.seller_name").value(DELETED_NAME));

        // The other person keeps the chat and the deal, under the placeholder, and cannot continue them.
        assertThat(count("notifications WHERE recipient_id=?", buyer)).isEqualTo(notificationsOfTheOtherPerson);
        mvc.perform(as(get("/api/conversations/" + conversation), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.seller_name").value(DELETED_NAME)).andExpect(jsonPath("$.messages.length()").value(2))
            .andExpect(jsonPath("$.contact_closed").value(true)).andExpect(jsonPath("$.blocked_by_me").value(false));
        mvc.perform(as(get("/api/conversations/" + soldThread), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.deal.status").value("completed"));
        mvc.perform(as(get("/api/conversations"), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].contact_closed").value(true)).andExpect(jsonPath("$[1].contact_closed").value(true));
        send(buyerToken, "No debe llegar").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));
        propose(buyerToken, conversation).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));

        // The account no longer exists for anyone else, while the review it wrote keeps counting.
        mvc.perform(as(get("/api/students/" + leaving), buyerToken)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/students/" + leaving + "/block"), buyerToken)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/students/" + leaving + "/reports"), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"other\"}")).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/students/" + buyer), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.review_count").value(1)).andExpect(jsonPath("$.reviews[0].reviewer_name").value(DELETED_NAME));
    }

    @Test
    void theFreedAddressCanRegisterANewAccount() throws Exception {
        closeAccount(leavingToken, leaving).andExpect(status().isOk());
        assertThat(count("students WHERE email=?", leavingEmail)).isZero();

        auth.register(leavingEmail, "Otra cuenta sintética", "Synthetic-test-password-2026!");

        var created = db.sql("SELECT id FROM students WHERE email=?").param(leavingEmail).query(UUID.class).single();
        assertThat(created).isNotEqualTo(leaving);
    }

    @Test
    void anOpenDealAsSellerOrBuyerHasToCloseFirstAndSpendsNoCode() throws Exception {
        propose(buyerToken, conversation).andExpect(status().isOk());
        mvc.perform(as(post("/api/me/deletion/code"), leavingToken)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("account.open_deals"));
        mvc.perform(as(post("/api/me/deletion/code"), buyerToken)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("account.open_deals"));
        verify(mail, never()).send(any(), any(), any(), any());
        assertThat(count("challenges WHERE student_id=?", leaving)).isZero();

        mvc.perform(as(post(thread("/deal/cancel")), buyerToken).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        closeAccount(leavingToken, leaving).andExpect(status().isOk());
    }

    @Test
    void aDealProposedAfterTheCodeWasSentStopsTheClosingAndTheCodeStillWorksOnceItEnds() throws Exception {
        var challenge = requestCode(leavingToken);
        var code = codeSentTo(leavingEmail);
        propose(buyerToken, conversation).andExpect(status().isOk());

        confirm(leavingToken, challenge, code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("account.open_deals"));
        mvc.perform(as(get("/api/auth/me"), leavingToken)).andExpect(status().isOk());

        mvc.perform(as(post(thread("/deal/cancel")), buyerToken).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        confirm(leavingToken, challenge, code).andExpect(status().isOk());
    }

    @Test
    void aFailureWhileClosingKeepsTheWholeAccountAndSpendsTheCode() throws Exception {
        var photo = objectKey(listing);
        var challenge = requestCode(leavingToken);
        var code = codeSentTo(leavingEmail);
        // The deal appears between the first check and the second one, which runs inside the closing transaction.
        doNothing().doThrow(DomainException.conflict("account.open_deals")).when(openDeals).requireClosable(leaving);

        confirm(leavingToken, challenge, code).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("account.open_deals"));

        assertThat(listingStatus(listing)).isEqualTo("available");
        assertThat(db.sql("SELECT email FROM students WHERE id=?").param(leaving).query(String.class).single()).isEqualTo(leavingEmail);
        mvc.perform(as(get("/api/auth/me"), leavingToken)).andExpect(status().isOk());
        verify(storage, never()).delete(photo);
        doCallRealMethod().when(openDeals).requireClosable(leaving);
        confirm(leavingToken, challenge, code).andExpect(status().isBadRequest());
    }

    @Test
    void wrongCodesCloseNothingAndUseUpTheCode() throws Exception {
        var challenge = requestCode(leavingToken);
        var code = codeSentTo(leavingEmail);
        var wrong = "000000".equals(code) ? "111111" : "000000";
        for (int attempt = 0; attempt < 5; attempt++) {
            confirm(leavingToken, challenge, wrong).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("auth.code_invalid"));
        }
        confirm(leavingToken, challenge, code).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/auth/me"), leavingToken)).andExpect(status().isOk());
        confirm(leavingToken, challenge, "12").andExpect(status().isBadRequest());
    }

    @Test
    void onlyADeletionCodeOfTheSameAccountCloses() throws Exception {
        var loginChallenge = auth.requestLoginCode(leavingEmail);
        var loginCode = ArgumentCaptor.forClass(String.class);
        verify(mail).send(eq(loginChallenge), eq(leavingEmail), eq("login"), loginCode.capture());
        confirm(leavingToken, loginChallenge, loginCode.getValue()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("auth.code_invalid"));
        assertThat(auth.loginWithCode(loginChallenge, loginCode.getValue())).isNotBlank();

        var theirs = requestCode(buyerToken);
        var theirCode = codeSentTo(email(buyer));
        confirm(leavingToken, theirs, theirCode).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("auth.code_invalid"));
        mvc.perform(as(get("/api/auth/me"), leavingToken)).andExpect(status().isOk());
        mvc.perform(as(get("/api/auth/me"), buyerToken)).andExpect(status().isOk());
        confirm(buyerToken, theirs, theirCode).andExpect(status().isOk());
    }

    @Test
    void closingTakesASessionAndTheClientHeaderAndCodesWaitAMinute() throws Exception {
        mvc.perform(post("/api/me/deletion/code").header("X-UPCX-Client", "mobile")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/me/deletion").header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
            .content("{\"challengeId\":\"" + UUID.randomUUID() + "\",\"code\":\"000000\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/me/deletion/code").header("Authorization", "Bearer " + leavingToken)).andExpect(status().isForbidden());

        var first = requestCode(leavingToken);
        var code = codeSentTo(leavingEmail);
        mvc.perform(as(post("/api/me/deletion/code"), leavingToken)).andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("auth.code_wait"));
        confirm(leavingToken, first, code).andExpect(status().isOk());
    }

    @Test
    void theWebSessionLeavesWithItsCookie() throws Exception {
        var cookie = new Cookie(SessionCredentials.COOKIE, leavingToken);
        var response = mvc.perform(post("/api/me/deletion/code").cookie(cookie).header("X-UPCX-Client", "web"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var challenge = UUID.fromString(JsonPath.<String>read(response, "$.challengeId"));

        mvc.perform(post("/api/me/deletion").cookie(cookie).header("X-UPCX-Client", "web").contentType(MediaType.APPLICATION_JSON)
                .content(verification(challenge, codeSentTo(leavingEmail))))
            .andExpect(status().isOk()).andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));

        mvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    private void completeSale(UUID thread) throws Exception {
        var path = "/api/conversations/" + thread;
        propose(buyerToken, thread).andExpect(status().isOk());
        mvc.perform(as(post(path + "/deal/accept"), leavingToken).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(as(post(path + "/deal/confirm"), buyerToken).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(as(post(path + "/deal/confirm"), leavingToken).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(as(post(path + "/reviews"), leavingToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"rating\":5,\"comment\":\"Reseña sintética\"}")).andExpect(status().isOk());
    }

    private ResultActions closeAccount(String token, UUID student) throws Exception {
        var challenge = requestCode(token);
        return confirm(token, challenge, codeSentTo(email(student)));
    }

    private UUID requestCode(String token) throws Exception {
        var response = mvc.perform(as(post("/api/me/deletion/code"), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.<String>read(response, "$.challengeId"));
    }

    private String codeSentTo(String address) {
        var code = ArgumentCaptor.forClass(String.class);
        verify(mail, atLeastOnce()).send(any(), eq(address), eq("delete"), code.capture());
        return code.getValue();
    }

    private ResultActions confirm(String token, UUID challenge, String code) throws Exception {
        return mvc.perform(as(post("/api/me/deletion"), token).contentType(MediaType.APPLICATION_JSON).content(verification(challenge, code)));
    }

    private static String verification(UUID challenge, String code) {
        return "{\"challengeId\":\"" + challenge + "\",\"code\":\"" + code + "\"}";
    }

    private ResultActions send(String token, String content) throws Exception {
        return mvc.perform(as(post(thread("/messages")), token).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"" + content + "\"}"));
    }

    private ResultActions propose(String token, UUID thread) throws Exception {
        return mvc.perform(as(post("/api/conversations/" + thread + "/deal"), token).contentType(MediaType.APPLICATION_JSON).content("""
            {"price":60.00,"campus":"Monterrico","meetingPoint":"Biblioteca","meetingAt":"%s"}""".formatted(OffsetDateTime.now().plusDays(1))));
    }

    private String thread(String suffix) { return "/api/conversations/" + conversation + suffix; }
    private String email(UUID student) { return db.sql("SELECT email FROM students WHERE id=?").param(student).query(String.class).single(); }
    private String listingStatus(UUID id) { return db.sql("SELECT status FROM listings WHERE id=?").param(id).query(String.class).single(); }
    private String objectKey(UUID id) {
        return db.sql("SELECT i.object_key FROM images i JOIN listings l ON l.image_id=i.id WHERE l.id=?").param(id).query(String.class).single();
    }
    private int count(String fromWhere, Object argument) {
        return db.sql("SELECT count(*) FROM " + fromWhere).param(argument).query(Integer.class).single();
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
