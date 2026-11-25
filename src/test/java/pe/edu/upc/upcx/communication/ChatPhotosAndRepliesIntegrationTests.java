package pe.edu.upc.upcx.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import pe.edu.upc.upcx.testing.SyntheticImages;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** A conversation carries private photos and answers to earlier messages, for its two students only. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class ChatPhotosAndRepliesIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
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
        conversation = trades.conversation(buyer, trades.listing(seller, true));
    }

    @AfterEach
    void removeSyntheticData() { trades.clean(); }

    @Test
    void aPhotoIsAMessageOnlyItsTwoStudentsCanOpen() throws Exception {
        var sent = mvc.perform(as(multipart(path("/photos")).file(photo()).param("caption", " Así está el libro "), buyerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Así está el libro"))
            .andExpect(jsonPath("$.image_id").isString()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(sent, "$.id");

        mvc.perform(as(get("/api/messages/" + id + "/photo"), sellerToken)).andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.IMAGE_PNG));
        mvc.perform(as(get("/api/messages/" + id + "/photo"), outsiderToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/messages/" + id + "/photo")).andExpect(status().isUnauthorized());
        // A chat photo is never served as a public listing photo.
        mvc.perform(get("/api/images/" + JsonPath.<String>read(sent, "$.image_id"))).andExpect(status().isNotFound());

        mvc.perform(as(get("/api/conversations"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].last_message_has_photo").value(true)).andExpect(jsonPath("$[0].unread_count").value(1));
    }

    @Test
    void aPhotoGoesWithoutWordsAndItsRetryIsTheSameMessage() throws Exception {
        var key = UUID.randomUUID().toString();
        var first = mvc.perform(as(multipart(path("/photos")).file(photo()).param("clientId", key), buyerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("")).andReturn().getResponse().getContentAsString();
        var second = mvc.perform(as(multipart(path("/photos")).file(photo()).param("clientId", key), buyerToken))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(second, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(count("messages WHERE conversation_id=?", conversation)).isEqualTo(1);
        assertThat(count("images WHERE owner_id=? AND purpose='chat_photo'", buyer)).isEqualTo(1);

        // The key of a photo cannot be reused for words.
        mvc.perform(as(post(path("/messages")), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"Hola\",\"clientId\":\"" + key + "\"}")).andExpect(status().isConflict());
    }

    @Test
    void anAnswerNamesAMessageOfItsOwnConversation() throws Exception {
        conversations.post(buyer, conversation, "¿Sigue disponible?");
        var question = db.sql("SELECT id FROM messages WHERE conversation_id=?").param(conversation).query(UUID.class).single();

        mvc.perform(as(post(path("/messages") + "?return=message"), sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"Sí, todavía\",\"replyTo\":\"" + question + "\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.reply_to_id").value(question.toString()));
        mvc.perform(as(multipart(path("/photos")).file(photo()).param("replyTo", question.toString()), sellerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reply_to_id").value(question.toString()));

        var other = trades.conversation(buyer, trades.listing(seller, true));
        mvc.perform(as(post("/api/conversations/" + other + "/messages"), buyerToken).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"Otro hilo\",\"replyTo\":\"" + question + "\"}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("message.reply_invalid"));
        assertThat(count("messages WHERE conversation_id=?", other)).isZero();
    }

    @Test
    void whatIsNotAnImageOrComesFromOutsideStoresNothing() throws Exception {
        var text = new MockMultipartFile("file", "nota.png", "image/png", "no es una imagen".getBytes());
        mvc.perform(as(multipart(path("/photos")).file(text), buyerToken)).andExpect(status().isBadRequest());
        mvc.perform(as(multipart(path("/photos")).file(photo()), outsiderToken)).andExpect(status().isForbidden());
        assertThat(count("messages WHERE conversation_id=?", conversation)).isZero();
        assertThat(count("images WHERE purpose='chat_photo' AND owner_id IN (?,?)", buyer, outsider)).isZero();
    }

    private MockMultipartFile photo() throws Exception {
        return new MockMultipartFile("file", "foto.png", "image/png", SyntheticImages.encoded("png"));
    }

    private String path(String tail) { return "/api/conversations/" + conversation + tail; }

    private int count(String from, Object... params) {
        return db.sql("SELECT count(*) FROM " + from).params(params).query(Integer.class).single();
    }

    private <B extends AbstractMockHttpServletRequestBuilder<B>> B as(B request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
