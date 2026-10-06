package pe.edu.upc.upcx;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ApiContractController {
    @GetMapping(value="/api/openapi.json", produces=MediaType.APPLICATION_JSON_VALUE)
    Resource contract() { return new ClassPathResource("openapi.json"); }
}
