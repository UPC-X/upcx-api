package pe.edu.upc.upcx.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.UUID;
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
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** A block closes new contact both ways without saying who asked for it, and leaves the history and open deals workable. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class StudentBlockIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID seller, buyer, listing, conversation;
    String sellerToken, buyerToken;

    @BeforeEach
    void createSyntheticConversation() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); buyer = trades.student();
        sellerToken = auth.createSession(seller); buyerToken = auth.createSession(buyer);
        listing = trades.listing(seller, false);
        conversation = trades.conversation(buyer, listing);
    }

    @AfterEach
    void removeSyntheticData() {
        db.sql("DELETE FROM student_blocks WHERE blocker_id IN (?,?)").params(seller, buyer).update();
        trades.clean();
    }

    @Test
    void aBlockClosesTheConversationForBothPeopleAndKeepsItsHistoryReadable() throws Exception {
        message(buyerToken, "Hola, ¿sigue disponible?").andExpect(status().isOk())
            .andExpect(jsonPath("$.contact_closed").value(false)).andExpect(jsonPath("$.blocked_by_me").value(false));

        block(sellerToken, buyer).andExpect(status().isOk()).andExpect(jsonPath("$.message").isString());

        for (var token : new String[]{sellerToken, buyerToken}) {
            message(token, "No debe llegar").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));
        }
        mvc.perform(as(get("/api/conversations/" + conversation), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.contact_closed").value(true)).andExpect(jsonPath("$.blocked_by_me").value(true))
            .andExpect(jsonPath("$.messages.length()").value(1));
        mvc.perform(as(get("/api/conversations/" + conversation), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.contact_closed").value(true)).andExpect(jsonPath("$.blocked_by_me").value(false))
            .andExpect(jsonPath("$.messages.length()").value(1));
        mvc.perform(as(get("/api/conversations"), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].contact_closed").value(true)).andExpect(jsonPath("$[0].blocked_by_me").value(false));
        mvc.perform(as(get("/api/conversations"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].contact_closed").value(true)).andExpect(jsonPath("$[0].blocked_by_me").value(true));
    }

    @Test
    void aBlockedPersonCannotOpenAConversationOnAnyListingOfTheOtherOne() throws Exception {
        block(buyerToken, seller).andExpect(status().isOk());
        var another = trades.listing(seller, false);
        for (var target : new UUID[]{listing, another}) {
            mvc.perform(as(post("/api/listings/" + target + "/contact"), buyerToken)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("contact.closed"));
        }
    }

    @Test
    void theCatalogHidesTheOtherPersonsListingsInBothDirections() throws Exception {
        mvc.perform(as(get("/api/listings?seller_id=" + seller), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1")).andExpect(jsonPath("$.length()").value(1));

        block(sellerToken, buyer).andExpect(status().isOk());
        mvc.perform(as(get("/api/listings?seller_id=" + seller), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "0")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(get("/api/listings?seller_id=" + seller), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        unblock(sellerToken, buyer).andExpect(status().isOk());
        block(buyerToken, seller).andExpect(status().isOk());
        mvc.perform(as(get("/api/listings?seller_id=" + seller), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "0"));
    }

    @Test
    void noNewAgreementCanBeReachedButAnOpenDealCanStillBeClosed() throws Exception {
        var proposal = """
            {"price":60.00,"campus":"Monterrico","meetingPoint":"Biblioteca","meetingAt":"%s"}""".formatted(OffsetDateTime.now().plusDays(1));
        var deal = mvc.perform(as(post(path("/deal")), buyerToken).contentType(MediaType.APPLICATION_JSON).content(proposal))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var dealId = com.jayway.jsonpath.JsonPath.<String>read(deal, "$.deal.id");

        block(sellerToken, buyer).andExpect(status().isOk());

        mvc.perform(as(post(path("/deal/accept")), sellerToken).contentType(MediaType.APPLICATION_JSON).content("{\"dealId\":\"" + dealId + "\"}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));
        mvc.perform(as(put(path("/deal")), buyerToken).contentType(MediaType.APPLICATION_JSON)
                .content(proposal.replace("{", "{\"dealId\":\"" + dealId + "\",")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));
        mvc.perform(as(post(path("/deal/cancel")), buyerToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"dealId\":\"" + dealId + "\",\"reason\":\"Ya no coordinamos\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deal.status").value("cancelled"));
        mvc.perform(as(post(path("/deal")), buyerToken).contentType(MediaType.APPLICATION_JSON).content(proposal))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("contact.closed"));
    }

    @Test
    void aMessageDeliveredBeforeTheBlockStillAnswersItsOwnRetry() throws Exception {
        var clientId = UUID.randomUUID();
        var body = "{\"content\":\"Mensaje sintético\",\"clientId\":\"" + clientId + "\"}";
        send(buyerToken, body).andExpect(status().isOk());
        block(sellerToken, buyer).andExpect(status().isOk());

        send(buyerToken, body).andExpect(status().isOk()).andExpect(jsonPath("$.messages.length()").value(1));
        send(buyerToken, "{\"content\":\"Mensaje nuevo\",\"clientId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isForbidden());
    }

    @Test
    void blockingIsIdempotentListedPerStudentAndUndoneByItsAuthorOnly() throws Exception {
        block(sellerToken, buyer).andExpect(status().isOk());
        block(sellerToken, buyer).andExpect(status().isOk());
        mvc.perform(as(get("/api/me/blocks"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1")).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$[0].student_id").value(buyer.toString())).andExpect(jsonPath("$[0].name").isString())
            .andExpect(jsonPath("$[0].created_at").isString()).andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(as(get("/api/me/blocks"), buyerToken)).andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));

        // The person who was blocked cannot lift it, and the profile only tells the author.
        unblock(buyerToken, seller).andExpect(status().isOk());
        message(buyerToken, "Sigue cerrado").andExpect(status().isForbidden());
        mvc.perform(as(get("/api/students/" + buyer), sellerToken)).andExpect(jsonPath("$.blocked_by_me").value(true));
        mvc.perform(as(get("/api/students/" + seller), buyerToken)).andExpect(jsonPath("$.blocked_by_me").value(false));

        unblock(sellerToken, buyer).andExpect(status().isOk());
        unblock(sellerToken, buyer).andExpect(status().isOk());
        message(buyerToken, "Ya puede llegar").andExpect(status().isOk()).andExpect(jsonPath("$.contact_closed").value(false));
        mvc.perform(as(get("/api/students/" + buyer), sellerToken)).andExpect(jsonPath("$.blocked_by_me").value(false));
    }

    @Test
    void blockingRequiresASessionAndAnotherExistingStudent() throws Exception {
        mvc.perform(post("/api/students/" + buyer + "/block").header("X-UPCX-Client", "mobile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/blocks")).andExpect(status().isUnauthorized());
        block(sellerToken, seller).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("block.self"));
        block(sellerToken, UUID.randomUUID()).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/me/blocks?limit=101"), sellerToken)).andExpect(status().isBadRequest());
        assertThat(db.sql("SELECT count(*) FROM student_blocks WHERE blocker_id=?").param(seller).query(Integer.class).single()).isZero();
    }

    private ResultActions block(String token, UUID target) throws Exception { return mvc.perform(as(post("/api/students/" + target + "/block"), token)); }
    private ResultActions unblock(String token, UUID target) throws Exception { return mvc.perform(as(delete("/api/students/" + target + "/block"), token)); }
    private ResultActions message(String token, String content) throws Exception { return send(token, "{\"content\":\"" + content + "\"}"); }
    private ResultActions send(String token, String body) throws Exception {
        return mvc.perform(as(post(path("/messages")), token).contentType(MediaType.APPLICATION_JSON).content(body));
    }
    private String path(String suffix) { return "/api/conversations/" + conversation + suffix; }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
