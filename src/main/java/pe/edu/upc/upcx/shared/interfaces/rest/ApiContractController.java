package pe.edu.upc.upcx.shared.interfaces.rest;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApiContractController {
    public static final String SWAGGER_UI = "/webjars/swagger-ui/5.17.14/index.html?url=/api/openapi.json";

    @GetMapping(value="/api/openapi.json", produces=MediaType.APPLICATION_JSON_VALUE)
    Resource contract() { return new ClassPathResource("openapi.json"); }

    /** Browser view of the published contract. It does not replace the JSON or the Bruno collection. */
    @GetMapping("/api/docs")
    void docs(HttpServletResponse response) throws IOException { response.sendRedirect(SWAGGER_UI); }
}
