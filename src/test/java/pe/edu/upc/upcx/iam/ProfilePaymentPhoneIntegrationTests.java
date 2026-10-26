package pe.edu.upc.upcx.iam;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
class ProfilePaymentPhoneIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    MockMvc mvc;
    UUID student;
    String token;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        student = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,verified) VALUES (?,?,'Synthetic student',true)")
            .params(student, "phone-" + student + "@upc.edu.pe").update();
        token = auth.createSession(student);
    }

    ResultActions update(String phone) throws Exception {
        return mvc.perform(put("/api/me/profile").header("X-UPCX-Client", "mobile").header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Updated student\",\"language\":\"en\",\"paymentPhone\":\"" + phone + "\"}"));
    }

    @Test void requiresNineDigitsForNewValuesAndAllowsClearing() throws Exception {
        for (var phone : new String[]{"12345678", "1234567890", "+51912345678", "912 345 678", "abcdefghi"}) {
            update(phone).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("profile.payment_phone_invalid"));
        }
        update("912345678").andExpect(status().isOk()).andExpect(jsonPath("$.payment_phone").value("912345678"));
        update("").andExpect(status().isOk()).andExpect(jsonPath("$.payment_phone").isEmpty());
    }

    @Test void preservesAnUnchangedLegacyValueWhileEditingOtherFields() throws Exception {
        db.sql("UPDATE students SET payment_phone='+51 912345678' WHERE id=?").param(student).update();
        update("+51 912345678").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Updated student"));
        update("+51 987654321").andExpect(status().isBadRequest());
        update("987654321").andExpect(status().isOk());
    }
}
