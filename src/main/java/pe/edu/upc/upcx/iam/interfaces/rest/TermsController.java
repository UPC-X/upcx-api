package pe.edu.upc.upcx.iam.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.application.internal.TermsService;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.TermsResource;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
public class TermsController {
    private final AuthService auth;
    private final TermsService terms;
    private final Messages messages;

    public TermsController(AuthService auth, TermsService terms, Messages messages) { this.auth = auth; this.terms = terms; this.messages = messages; }

    @PostMapping("/api/me/terms") Map<?,?> accept(HttpServletRequest req, @Valid @RequestBody TermsResource resource) {
        terms.accept(auth.current(SessionCredentials.token(req)).id(), resource.version());
        return messages.body("terms.accepted");
    }
}
