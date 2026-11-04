package pe.edu.upc.upcx.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.SessionToken;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
class SessionLifetimeIntegrationTests {
    private static final String PASSWORD = "Synthetic-test-password-2026!";
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired JdbcClient db;
    @MockitoBean OtpMailer mail;
    private final Map<UUID, String> codes = new ConcurrentHashMap<>();
    MockMvc mvc;
    String email;

    @BeforeEach
    void createVerifiedAccount() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        doAnswer(call -> {
            codes.put(call.getArgument(0), call.getArgument(3));
            return null;
        }).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
        email = "sesion-" + UUID.randomUUID() + "@upc.edu.pe";
        var challenge = auth.register(email, "Cuenta Sintética", PASSWORD);
        auth.verify(challenge, codes.get(challenge), ChallengePurpose.VERIFY, null);
    }

    @AfterEach
    void cleanSyntheticAccount() {
        db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
        db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
        db.sql("DELETE FROM students WHERE email=?").param(email).update();
    }

    private ResultActions signIn(String client) throws Exception {
        return mvc.perform(post("/api/auth/login").header("X-UPCX-Client", client).contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
    }

    private String signInOnTheApp() throws Exception {
        var body = signIn("mobile").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.token");
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token));
    }

    private void endsIn(String token, String interval) {
        db.sql("UPDATE sessions SET expires_at=now() + ?::interval WHERE token_hash=?").params(interval, new SessionToken(token).digest()).update();
    }

    private double daysLeft(String token) {
        return db.sql("SELECT extract(epoch FROM expires_at - now()) / 86400 FROM sessions WHERE token_hash=?")
            .param(new SessionToken(token).digest()).query(Double.class).single();
    }

    @Test
    void theAppGetsThirtyDaysAndTheWebKeepsItsTwelveHours() throws Exception {
        assertThat(daysLeft(signInOnTheApp())).isBetween(29.9, 30.1);

        signIn("web").andExpect(status().isOk()).andExpect(jsonPath("$.token").doesNotExist())
            .andExpect(header().string("Set-Cookie", containsString("Max-Age=43200")));
        assertThat(daysLeft(auth.login(email, PASSWORD))).isBetween(0.4, 0.6);
    }

    @Test
    void usingTheAppRenewsItsSession() throws Exception {
        var token = signInOnTheApp();
        endsIn(token, "1 day");

        me(token).andExpect(status().isOk());

        assertThat(daysLeft(token)).isBetween(29.9, 30.1);
    }

    @Test
    void aSessionUsedTodayIsNotWrittenAgain() throws Exception {
        var token = signInOnTheApp();
        endsIn(token, "29 days 12 hours");

        me(token).andExpect(status().isOk());

        assertThat(daysLeft(token)).isBetween(29.4, 29.6);
    }

    @Test
    void thirtyDaysWithoutUseEndTheSessionForGood() throws Exception {
        var token = signInOnTheApp();
        endsIn(token, "-1 minute");

        me(token).andExpect(status().isUnauthorized());

        assertThat(daysLeft(token)).isNegative();
    }

    @Test
    void aWebSessionIsNeverRenewed() throws Exception {
        var token = auth.login(email, PASSWORD);
        endsIn(token, "1 hour");

        me(token).andExpect(status().isOk());

        assertThat(daysLeft(token)).isLessThan(0.1);
    }

    @Test
    void recoveringThePasswordClosesTheSessionOfALostPhone() throws Exception {
        var token = signInOnTheApp();
        db.sql("UPDATE challenges SET created_at=created_at - interval '2 minutes' WHERE student_id=(SELECT id FROM students WHERE email=?)")
            .param(email).update();

        var reset = auth.request(email, ChallengePurpose.RESET);
        auth.verify(reset, codes.get(reset), ChallengePurpose.RESET, PASSWORD + "-nueva");

        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void theSignInByCodeNoLongerExists() throws Exception {
        for (var route : new String[] {"/api/auth/code", "/api/auth/code/verify"}) {
            mvc.perform(post(route).header("X-UPCX-Client", "mobile").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().is4xxClientError());
        }
    }
}
