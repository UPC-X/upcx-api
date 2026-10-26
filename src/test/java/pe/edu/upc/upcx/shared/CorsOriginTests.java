package pe.edu.upc.upcx.shared;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class CorsOriginTests {
    @Autowired WebApplicationContext context;

    ResultActions preflight(String origin) throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        return mvc.perform(options("/api/auth/register").header("Origin", origin)
            .header("Access-Control-Request-Method", "POST")
            .header("Access-Control-Request-Headers", "content-type,x-upcx-client"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:4200", "http://localhost:4200"})
    void localDevServerIsAllowedUnderEitherLoopbackName(String origin) throws Exception {
        preflight(origin).andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", origin));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:5173", "https://evil.example"})
    void otherOriginsStayRejected(String origin) throws Exception {
        preflight(origin).andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void totalCountHeaderIsReadableByTheWebApp() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/meta").header("Origin", "http://localhost:4200"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Total-Count")))
            .andExpect(header().string("Access-Control-Expose-Headers", containsString("Retry-After")))
            .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Request-Id")));
    }
}
