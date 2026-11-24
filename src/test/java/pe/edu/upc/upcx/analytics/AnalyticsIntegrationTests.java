package pe.edu.upc.upcx.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink;
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink.Captured;
import pe.edu.upc.upcx.analytics.interfaces.acl.AnalyticsAccountClosure;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;

/** Nothing is measured without consent, only planned events and fields leave the API, and the condition is stable. */
@SpringBootTest(properties = {"upcx.mail-provider=smtp", "upcx.analytics.environment=test"})
class AnalyticsIntegrationTests {
    private static final String EVENTS = "/api/me/analytics/events";
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired AnalyticsAccountClosure closure;
    @MockitoBean AnalyticsSink sink;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID student;
    String token;

    @BeforeEach
    void createSyntheticStudent() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        student = trades.student();
        token = auth.createSession(student);
    }

    @AfterEach
    void removeSyntheticData() { trades.clean(); }

    @Test
    void withoutConsentNothingLeavesTheApiAndTheUsualScreensApply() throws Exception {
        mvc.perform(as(get("/api/me/analytics"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.consent").value(false))
            .andExpect(jsonPath("$.current_version").value("2026-11"))
            .andExpect(jsonPath("$.experiments").isEmpty());
        events("{\"events\":[" + event("search_completed", "{\"filters\":2,\"results\":7,\"has_query\":true}") + "]}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(0));
        verify(sink, never()).send(anyList());
    }

    @Test
    void consentAssignsAStableConditionAndEventsCarryOnlyThePlannedFields() throws Exception {
        decide("{\"consent\":true,\"version\":\"2025-01\"}").andExpect(status().isConflict());
        var first = decide("{\"consent\":true,\"version\":\"2026-11\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.consent").value(true))
            .andReturn().getResponse().getContentAsString();
        var again = mvc.perform(as(get("/api/me/analytics"))).andReturn().getResponse().getContentAsString();
        assertThat(again).isEqualTo(first).containsPattern("\"ex02_contacto\":\"[AB]\"");

        events("{\"events\":[" + event("listing_detail_ended", "{\"visit\":\"" + UUID.randomUUID() + "\",\"outcome\":\"contact\",\"active_seconds\":42}") + "]}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1));
        var sent = captured();
        assertThat(sent).hasSize(1);
        var e = sent.get(0);
        assertThat(e.name()).isEqualTo("listing_detail_ended");
        assertThat(e.analyticsId()).isEqualTo(key()).isNotEqualTo(student);
        assertThat(e.properties()).containsEntry("client", "mobile").containsEntry("environment", "test")
            .containsEntry("outcome", "contact").containsKey("$feature/ex02_contacto").containsKey("$set")
            .doesNotContainKeys("email", "name", "student_id");
    }

    @Test
    void unplannedEventsFieldsAndValuesAreRefused() throws Exception {
        decide("{\"consent\":true,\"version\":\"2026-11\"}").andExpect(status().isOk());
        events("{\"events\":[" + event("page_view", "{}") + "]}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("analytics.event_unknown"));
        events("{\"events\":[" + event("search_completed", "{\"query\":\"calculadora\"}") + "]}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("analytics.property_not_allowed"));
        events("{\"events\":[" + event("task_technical_failure", "{\"task\":\"publicar\",\"error_code\":\"Error: alex@upc.edu.pe\"}") + "]}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("analytics.property_invalid"));
        var many = new ArrayList<String>();
        for (int i = 0; i < 21; i++) many.add(event("listing_saved", "{}"));
        events("{\"events\":[" + String.join(",", many) + "]}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("analytics.too_many_events"));
        verify(sink, never()).send(anyList());
    }

    @Test
    void withdrawingStopsTheEventsAndANewConsentCannotBeJoinedToTheOldOne() throws Exception {
        decide("{\"consent\":true,\"version\":\"2026-11\"}").andExpect(status().isOk());
        var before = key();
        decide("{\"consent\":false}").andExpect(status().isOk()).andExpect(jsonPath("$.consent").value(false))
            .andExpect(jsonPath("$.experiments").isEmpty());
        events("{\"events\":[" + event("listing_saved", "{}") + "]}").andExpect(jsonPath("$.accepted").value(0));
        verify(sink, never()).send(anyList());
        decide("{\"consent\":true,\"version\":\"2026-11\"}").andExpect(status().isOk());
        assertThat(key()).isNotNull().isNotEqualTo(before);
        closure.close(student);
        assertThat(db.sql("SELECT count(*) FROM analytics_consents WHERE student_id=?").param(student).query(Long.class).single()).isZero();
    }

    @Test
    void aStoredMessageCountsForItsSenderOnce() throws Exception {
        var seller = trades.student();
        var conversation = trades.conversation(student, trades.listing(seller, false));
        decide("{\"consent\":true,\"version\":\"2026-11\"}").andExpect(status().isOk());
        var clientId = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mvc.perform(as(post("/api/conversations/" + conversation + "/messages?return=message")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Hola, ¿sigue disponible?\",\"clientId\":\"" + clientId + "\"}")).andExpect(status().isOk());
        }
        var sent = captured().stream().filter(e -> e.name().equals("conversation_message_created")).toList();
        assertThat(sent).hasSize(2);
        assertThat(sent.get(0).id()).as("a retry keeps the event id").isEqualTo(sent.get(1).id());
        assertThat(sent.get(0).properties()).doesNotContainKey("content");
    }

    private List<Captured> captured() {
        @SuppressWarnings("unchecked") ArgumentCaptor<List<Captured>> batches = ArgumentCaptor.forClass(List.class);
        verify(sink, atLeastOnce()).send(batches.capture());
        var all = batches.getAllValues().stream().flatMap(List::stream).toList();
        clearInvocations(sink);
        return all;
    }

    private UUID key() {
        return db.sql("SELECT analytics_id FROM analytics_consents WHERE student_id=?").param(student).query(UUID.class).optional().orElse(null);
    }

    private static String event(String name, String properties) {
        return "{\"id\":\"" + UUID.randomUUID() + "\",\"name\":\"" + name + "\",\"properties\":" + properties + "}";
    }

    private ResultActions decide(String json) throws Exception {
        return mvc.perform(as(put("/api/me/analytics")).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions events(String json) throws Exception {
        return mvc.perform(as(post(EVENTS)).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile");
    }
}
