package pe.edu.upc.upcx.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.iam.application.internal.AuthService;

@SpringBootTest
@Transactional
class GuestSupportIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    MockMvc mvc;
    String address;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        address = "synthetic-" + UUID.randomUUID();
    }

    ResultActions submit(String content) throws Exception {
        return mvc.perform(post("/api/support/guest").with(request -> { request.setRemoteAddr(address); return request; })
            .header("X-UPCX-Client", "web").contentType(MediaType.APPLICATION_JSON).content(content));
    }

    @Test void storesTheRequestWithoutCreatingOrLinkingAnAccount() throws Exception {
        var student = UUID.randomUUID();
        var email = "guest-" + student + "@upc.edu.pe";
        db.sql("INSERT INTO students(id,email,name,verified) VALUES (?,?,'Synthetic visitor',true)").params(student, email).update();
        var response = submit("{\"email\":\"" + email.toUpperCase(java.util.Locale.ROOT)
            + "\",\"subject\":\"  Demo  \",\"body\":\"  Private synthetic question  \"}")
            .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.id").isString()).andExpect(jsonPath("$.status").value("open"))
            .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.body").doesNotExist())
            .andReturn().getResponse().getContentAsString();
        var row = db.sql("SELECT student_id,contact_email,subject,body FROM support_tickets WHERE contact_email=?").param(email).query().singleRow();
        assertThat(row.get("student_id")).isNull();
        assertThat(row.get("subject")).isEqualTo("Demo");
        assertThat(row.get("body")).isEqualTo("Private synthetic question");
        mvc.perform(get("/api/me/support").header("Authorization", "Bearer " + auth.createSession(student)))
            .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));
        assertThat(response).doesNotContain(email);
        mvc.perform(get("/api/me/support")).andExpect(status().isUnauthorized());
    }

    @Test void rejectsInvalidFieldsBeforeConsumingTheVisitorBudget() throws Exception {
        for (var email : new String[]{"", "not-an-email", "a@", "a b@example.test"}) {
            submit("{\"email\":\"" + email + "\",\"subject\":\"Demo\",\"body\":\"Question\"}")
                .andExpect(status().isBadRequest());
        }
        for (var content : new String[]{"{}", "{\"email\":\"visitor@example.test\",\"subject\":\" \",\"body\":\"Question\"}",
            "{\"email\":\"visitor@example.test\",\"subject\":\"Demo\",\"body\":\"" + "x".repeat(2001) + "\"}"}) {
            submit(content).andExpect(status().isBadRequest());
        }
        for (int number = 0; number < 5; number++) submit(valid()).andExpect(status().isCreated());
    }

    @Test void enforcesASharedIpBudgetAndRequiresTheClientHeader() throws Exception {
        mvc.perform(post("/api/support/guest").contentType(MediaType.APPLICATION_JSON).content(valid()))
            .andExpect(status().isForbidden());
        for (int number = 0; number < 5; number++) submit(valid()).andExpect(status().isCreated());
        submit(valid()).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.code").value("request.rate_limited"));
        address += "-other";
        submit(valid()).andExpect(status().isCreated());
    }

    private String valid() { return "{\"email\":\"visitor@example.test\",\"subject\":\"Synthetic demo\",\"body\":\"Synthetic question\"}"; }
}
