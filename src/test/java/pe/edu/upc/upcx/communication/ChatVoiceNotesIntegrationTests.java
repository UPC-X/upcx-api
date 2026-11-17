package pe.edu.upc.upcx.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealExpiryService;

/**
 * Voice notes are private messages of a conversation, and a deal can be closed on the price alone when its two students
 * settle where and when in the chat.
 */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class ChatVoiceNotesIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealExpiryService expiry;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID seller, buyer, outsider, conversation;
    String sellerToken, buyerToken, outsiderToken;

    @BeforeEach
    void createSyntheticConversation() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); buyer = trades.student(); outsider = trades.student();
        sellerToken = auth.createSession(seller); buyerToken = auth.createSession(buyer); outsiderToken = auth.createSession(outsider);
        conversation = trades.conversation(buyer, trades.listing(seller, false));
    }

    @AfterEach
    void removeSyntheticData() { trades.clean(); }

    @Test
    void aVoiceNoteIsAMessageOnlyItsTwoStudentsCanHear() throws Exception {
        var sent = mvc.perform(as(multipart(path("/voice-notes")).file(voice()).param("durationMs", "4200"), buyerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").value(""))
            .andExpect(jsonPath("$.voice_note_id").isString()).andExpect(jsonPath("$.voice_duration_ms").value(4200))
            .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(sent, "$.id");

        mvc.perform(as(get("/api/messages/" + id + "/voice"), sellerToken)).andExpect(status().isOk())
            .andExpect(content().contentType("audio/mp4")).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(as(get("/api/messages/" + id + "/voice"), outsiderToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/messages/" + id + "/voice")).andExpect(status().isUnauthorized());

        mvc.perform(as(get("/api/conversations"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].last_message_has_voice").value(true)).andExpect(jsonPath("$[0].last_message_has_photo").value(false));
        mvc.perform(as(get(path("/messages")), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].voice_duration_ms").value(4200));
    }

    @Test
    void aVoiceNoteRetryIsTheSameMessageAndItsKeyCannotCarryWords() throws Exception {
        var key = UUID.randomUUID().toString();
        var first = mvc.perform(as(multipart(path("/voice-notes")).file(voice()).param("durationMs", "1500").param("clientId", key), buyerToken))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var second = mvc.perform(as(multipart(path("/voice-notes")).file(voice()).param("durationMs", "1500").param("clientId", key), buyerToken))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(second, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(count("voice_notes WHERE owner_id=?", buyer)).isEqualTo(1);
        mvc.perform(as(post(path("/messages")), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"Hola\",\"clientId\":\"" + key + "\"}")).andExpect(status().isConflict());
    }

    @Test
    void whatIsNotAShortRecordingOrComesFromOutsideStoresNothing() throws Exception {
        var text = new MockMultipartFile("file", "nota.m4a", "audio/mp4", "no es audio".getBytes());
        mvc.perform(as(multipart(path("/voice-notes")).file(text).param("durationMs", "2000"), buyerToken))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("voice.format_invalid"));
        mvc.perform(as(multipart(path("/voice-notes")).file(voice()).param("durationMs", "120001"), buyerToken))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("voice.duration_invalid"));
        mvc.perform(as(multipart(path("/voice-notes")).file(voice()).param("durationMs", "2000"), outsiderToken))
            .andExpect(status().isForbidden());
        assertThat(count("messages WHERE conversation_id=?", conversation)).isZero();
        assertThat(count("voice_notes WHERE owner_id IN (?,?)", buyer, outsider)).isZero();
    }

    @Test
    void aDealClosedOnThePriceAloneHasNoNoShowAndExpiresAWeekAfterTheAgreement() throws Exception {
        mvc.perform(as(post(path("/deal")), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"price\":55.00,\"campus\":\"Monterrico\",\"meetingPoint\":\"  \"}")).andExpect(status().isOk());
        var deal = db.sql("SELECT id FROM deals WHERE conversation_id=?").param(conversation).query(UUID.class).single();
        assertThat(count("deals WHERE id=? AND meeting_point IS NULL AND meeting_at IS NULL AND agreed_at IS NULL", deal)).isEqualTo(1);

        mvc.perform(as(post(path("/deal/accept")), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"dealId\":\"" + deal + "\"}")).andExpect(status().isOk());
        assertThat(count("deals WHERE id=? AND status='agreed' AND agreed_at IS NOT NULL", deal)).isEqualTo(1);
        mvc.perform(as(post(path("/deal/no-show")), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"dealId\":\"" + deal + "\"}")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("deal.no_show_without_time"));

        expiry.expireOverdue();
        assertThat(count("deals WHERE id=? AND status='agreed'", deal)).as("the week is not over yet").isEqualTo(1);
        db.sql("UPDATE deals SET agreed_at=now() - interval '8 days' WHERE id=?").param(deal).update();
        expiry.expireOverdue();
        assertThat(count("deals WHERE id=? AND status='cancelled'", deal)).isEqualTo(1);
    }

    @Test
    void aTradeWithoutTimeIsDatedInTheHistoryByItsAgreement() throws Exception {
        mvc.perform(as(post(path("/deal")), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"price\":20.00,\"campus\":\"Monterrico\"}")).andExpect(status().isOk());
        var deal = db.sql("SELECT id FROM deals WHERE conversation_id=?").param(conversation).query(UUID.class).single();
        mvc.perform(as(post(path("/deal/accept")), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"dealId\":\"" + deal + "\"}")).andExpect(status().isOk());
        for (var token : new String[] {buyerToken, sellerToken})
            mvc.perform(as(post(path("/deal/confirm")), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"dealId\":\"" + deal + "\"}")).andExpect(status().isOk());
        assertThat(count("deals WHERE id=? AND status='completed'", deal)).isEqualTo(1);

        // Earlier apps read meeting_at as required: a trade without time carries the day it was agreed.
        mvc.perform(as(get("/api/me/history"), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].deal_id").value(deal.toString()))
            .andExpect(jsonPath("$[0].meeting_at").isNotEmpty());
    }

    /** The header of an MP4 audio file as phones record it, padded with silence-like bytes. */
    private MockMultipartFile voice() {
        var bytes = Arrays.copyOf(new byte[] {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'M', '4', 'A', ' ', 0, 0, 0, 0}, 2048);
        return new MockMultipartFile("file", "nota.m4a", "audio/mp4", bytes);
    }

    private String path(String tail) { return "/api/conversations/" + conversation + tail; }

    private int count(String from, Object... params) {
        return db.sql("SELECT count(*) FROM " + from).params(params).query(Integer.class).single();
    }

    private <B extends AbstractMockHttpServletRequestBuilder<B>> B as(B request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
