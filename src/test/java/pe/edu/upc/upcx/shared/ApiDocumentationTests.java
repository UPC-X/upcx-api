package pe.edu.upc.upcx.shared;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.shared.interfaces.rest.ApiContractController;

@SpringBootTest
class ApiDocumentationTests {
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void client() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test
    void theDocumentationPageShowsTheUpcxContractWithoutSendingRequests() throws Exception {
        mvc.perform(get("/api/docs"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(content().string(containsString("url: '/api/openapi.json'")))
            .andExpect(content().string(containsString("supportedSubmitMethods: []")))
            .andExpect(content().string(not(containsString("petstore"))));
        mvc.perform(get(ApiContractController.SWAGGER_UI + "swagger-ui-bundle.js")).andExpect(status().isOk());
        mvc.perform(get(ApiContractController.SWAGGER_UI + "swagger-ui.css")).andExpect(status().isOk());
        mvc.perform(get("/api/openapi.json")).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    @Test
    void everyResponseCarriesARequestIdIncludingRefusals() throws Exception {
        mvc.perform(get("/api/meta")).andExpect(status().isOk()).andExpect(header().exists("X-Request-Id"));
        mvc.perform(post("/api/auth/logout")).andExpect(status().isForbidden()).andExpect(header().exists("X-Request-Id"));
        mvc.perform(options("/api/auth/register").header("Origin", "https://evil.example").header("Access-Control-Request-Method", "POST"))
            .andExpect(status().isForbidden()).andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void theWebCanReadTheRequestId() throws Exception {
        mvc.perform(get("/api/meta").header("Origin", "http://localhost:4200"))
            .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Request-Id")));
    }
}
