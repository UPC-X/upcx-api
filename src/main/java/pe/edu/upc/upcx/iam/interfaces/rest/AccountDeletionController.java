package pe.edu.upc.upcx.iam.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.application.internal.AccountDeletionService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.VerifyResource;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api/me/deletion")
public class AccountDeletionController {
    private final AuthService auth;
    private final AccountDeletionService deletion;
    private final Messages messages;
    private final boolean secure;

    public AccountDeletionController(AuthService auth, AccountDeletionService deletion, Messages messages, @Value("${upcx.cookie-secure}") boolean secure) {
        this.auth = auth; this.deletion = deletion; this.messages = messages; this.secure = secure;
    }

    @PostMapping("/code") Map<?,?> code(HttpServletRequest req) {
        return Map.of("challengeId", deletion.requestCode(auth.current(SessionCredentials.token(req)).id()));
    }

    @PostMapping Map<?,?> delete(HttpServletRequest req, HttpServletResponse res, @Valid @RequestBody VerifyResource r) {
        deletion.delete(auth.current(SessionCredentials.token(req)).id(), r.challengeId(), r.code());
        res.addHeader("Set-Cookie", SessionCredentials.cookie("", 0, secure));
        return messages.body("account.deleted");
    }
}
