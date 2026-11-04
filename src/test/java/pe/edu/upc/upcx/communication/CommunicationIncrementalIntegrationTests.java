package pe.edu.upc.upcx.communication;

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
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** Polling and retries keep a stable message stream even when timestamps tie or two retries arrive together. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class CommunicationIncrementalIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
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
        listing = trades.listing(seller, true);
        conversation = trades.conversation(buyer, listing);
    }

    @AfterEach
    void removeSyntheticData() { trades.clean(); }

    @Test
    void conditionalPollingTracksMessagesNamesListingAndBlocksWithoutLeakingToOutsiders() throws Exception {
        var path = "/api/conversations/" + conversation + "?include_messages=false";
        var first = mvc.perform(as(get(path), sellerToken)).andExpect(status().isOk()).andReturn().getResponse();
        var etag = first.getHeader("ETag");
        assertThat(etag).isNotBlank();
        mvc.perform(as(get(path).header("If-None-Match", etag), sellerToken)).andExpect(status().isNotModified());
        mvc.perform(as(get(path).header("If-None-Match", etag), outsiderToken)).andExpect(status().isForbidden());
        conversations.post(buyer, conversation, "Cambio sintético");
        var changed = mvc.perform(as(get(path).header("If-None-Match", etag), sellerToken)).andExpect(status().isOk()).andReturn().getResponse();
        var messageTag = changed.getHeader("ETag");
        assertThat(messageTag).isNotEqualTo(etag);
        db.sql("UPDATE students SET name='Nombre cambiado' WHERE id=?").param(buyer).update();
        var named = mvc.perform(as(get(path).header("If-None-Match", messageTag), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.buyer_name").value("Nombre cambiado")).andReturn().getResponse().getHeader("ETag");
        db.sql("INSERT INTO student_blocks(blocker_id,blocked_id) VALUES (?,?)").params(buyer, seller).update();
        try {
            mvc.perform(as(get(path).header("If-None-Match", named), sellerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.contact_closed").value(true));
        } finally { db.sql("DELETE FROM student_blocks WHERE blocker_id=?").param(buyer).update(); }
    }

    @Test
    void compactSendAndItsRetryReturnTheSameSingleMessage() throws Exception {
        var key = UUID.randomUUID();
        var request = "{\"content\":\"Mensaje compacto\",\"clientId\":\"" + key + "\"}";
        var first = mvc.perform(as(post(messagePath(conversation) + "?return=message"), buyerToken)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
            .andExpect(jsonPath("$.client_id").value(key.toString())).andExpect(jsonPath("$.messages").doesNotExist())
            .andReturn().getResponse().getContentAsString();
        var second = mvc.perform(as(post(messagePath(conversation) + "?return=message"), buyerToken)
            .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);
        assertThat(messageCount(conversation)).isEqualTo(1);
    }

    @Test
    void retryingAMessageKeepsItsIdAndActivityButChangedContentConflicts() throws Exception {
        var key = UUID.randomUUID();
        send(buyerToken, conversation, key, "Texto sintético").andExpect(status().isOk())
            .andExpect(jsonPath("$.messages[0].client_id").value(key.toString()));
        var original = db.sql("SELECT id FROM messages WHERE conversation_id=?").param(conversation).query(UUID.class).single();
        var activity = db.sql("SELECT last_activity_at FROM conversations WHERE id=?").param(conversation).query().singleRow().get("last_activity_at");
        send(buyerToken, conversation, key, "Texto sintético").andExpect(status().isOk())
            .andExpect(jsonPath("$.messages.length()").value(1))
            .andExpect(jsonPath("$.messages[0].id").value(original.toString()));
        assertThat(db.sql("SELECT last_activity_at FROM conversations WHERE id=?").param(conversation).query().singleRow().get("last_activity_at")).isEqualTo(activity);
        send(buyerToken, conversation, key, "Texto distinto").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").isString());
        assertThat(messageCount(conversation)).isEqualTo(1);
        send(sellerToken, conversation, key, "Misma clave, otro emisor").andExpect(status().isOk());
        var other = trades.conversation(buyer, trades.listing(seller, true));
        send(buyerToken, other, key, "Misma clave, otro hilo").andExpect(status().isOk());
        assertThat(messageCount(conversation)).isEqualTo(2);
        assertThat(messageCount(other)).isEqualTo(1);
    }

    @Test
    void simultaneousRetriesCommitOnlyOneMessageAndOneUnreadItem() throws Exception {
        var key = UUID.randomUUID();
        var gate = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(2);
        try {
            var first = workers.submit(() -> { gate.await(); return send(buyerToken, conversation, key, "Reintento concurrente").andReturn().getResponse().getStatus(); });
            var second = workers.submit(() -> { gate.await(); return send(buyerToken, conversation, key, "Reintento concurrente").andReturn().getResponse().getStatus(); });
            gate.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(messageCount(conversation)).isEqualTo(1);
            mvc.perform(as(get("/api/me/summary"), sellerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread_messages").value(1))
                .andExpect(jsonPath("$.unread_conversations").value(1));
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void incrementalCursorUsesIdToBreakTimestampTiesWithoutMarkingAnythingRead() throws Exception {
        var first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var third = UUID.fromString("00000000-0000-0000-0000-000000000003");
        for (var id : new UUID[]{third, first, second}) {
            db.sql("INSERT INTO messages(id,conversation_id,sender_id,content,created_at) VALUES (?,?,?,'Mensaje sintético','2026-10-01T10:00:00Z')")
                .params(id, conversation, buyer).update();
        }
        mvc.perform(as(get(messagePath(conversation) + "?limit=2"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].id").value(first.toString()))
            .andExpect(jsonPath("$[1].id").value(second.toString()));
        mvc.perform(as(get(messagePath(conversation) + "?after=" + second + "&limit=2"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(third.toString()));
        mvc.perform(as(get(messagePath(conversation) + "?after=" + third), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(get("/api/conversations/" + conversation + "?include_messages=false"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.messages.length()").value(0)).andExpect(jsonPath("$.deal_history").isArray());
        mvc.perform(as(get("/api/me/summary"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.unread_messages").value(3));
    }

    @Test
    void aCursorMustBelongToTheThreadAndOutsidersCannotReadOrPost() throws Exception {
        conversations.post(buyer, conversation, "Mensaje del primer hilo");
        var cursor = db.sql("SELECT id FROM messages WHERE conversation_id=?").param(conversation).query(UUID.class).single();
        var other = trades.conversation(buyer, trades.listing(seller, true));
        mvc.perform(as(get(messagePath(other) + "?after=" + cursor), sellerToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get(messagePath(other) + "?after=" + UUID.randomUUID()), sellerToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get(messagePath(conversation)), outsiderToken)).andExpect(status().isForbidden());
        send(outsiderToken, conversation, UUID.randomUUID(), "Intruso sintético").andExpect(status().isForbidden());
        mvc.perform(get(messagePath(conversation))).andExpect(status().isUnauthorized());
        mvc.perform(as(get(messagePath(conversation) + "?limit=101"), sellerToken)).andExpect(status().isBadRequest());
        mvc.perform(as(get(messagePath(conversation) + "?after=invalid"), sellerToken)).andExpect(status().isBadRequest());
        assertThat(messageCount(conversation)).isEqualTo(1);
    }

    @Test
    void listingAndUnreadFiltersAffectBothRowsAndTheTotal() throws Exception {
        var otherListing = trades.listing(seller, true);
        var other = trades.conversation(buyer, otherListing);
        conversations.post(buyer, conversation, "Mensaje sin leer");
        mvc.perform(as(get("/api/conversations?listing_id=" + listing + "&unread=true&limit=1"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
            .andExpect(jsonPath("$[0].id").value(conversation.toString()));
        mvc.perform(as(get("/api/conversations?listing_id=" + otherListing + "&unread=true"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"))
            .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(post("/api/conversations/" + conversation + "/read"), sellerToken)).andExpect(status().isOk());
        mvc.perform(as(get("/api/conversations?unread=true"), sellerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));
        mvc.perform(as(get("/api/conversations?listing_id=" + otherListing), buyerToken))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
            .andExpect(jsonPath("$[0].id").value(other.toString()));
    }

    private ResultActions send(String token, UUID thread, UUID clientId, String content) throws Exception {
        return mvc.perform(as(post(messagePath(thread)), token).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"" + content + "\",\"clientId\":\"" + clientId + "\"}"));
    }

    private String messagePath(UUID thread) { return "/api/conversations/" + thread + "/messages"; }

    private int messageCount(UUID thread) {
        return db.sql("SELECT count(*) FROM messages WHERE conversation_id=?").param(thread).query(Integer.class).single();
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
