package pe.edu.upc.upcx.iam.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.application.internal.TermsService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.CredentialsResource;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.EmailResource;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.RegisterResource;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.ResendResource;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.ResetResource;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.VerifyResource;
import pe.edu.upc.upcx.iam.interfaces.rest.transform.StudentProfileAssembler;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final TermsService terms;
    private final Messages messages;
    private final boolean secure;

    public AuthController(AuthService auth, TermsService terms, Messages messages, @Value("${upcx.cookie-secure}") boolean secure) {
        this.auth = auth; this.terms = terms; this.messages = messages; this.secure = secure;
    }

    @PostMapping("/register") Map<?,?> register(@Valid @RequestBody RegisterResource r) { return Map.of("challengeId", auth.register(r.email(), r.name(), r.password(), r.termsVersion())); }
    @PostMapping("/resend") Map<?,?> resend(@Valid @RequestBody ResendResource r) { return Map.of("challengeId", auth.request(r.email(), ChallengePurpose.VERIFY, r.challengeId())); }
    @PostMapping("/verify") Map<?,?> verify(@Valid @RequestBody VerifyResource r) {
        var student = auth.verify(r.challengeId(), r.code(), ChallengePurpose.VERIFY, null);
        return messages.body(auth.hasPassword(student) ? "auth.email_verified" : "auth.email_verified_no_password");
    }
    @PostMapping("/forgot") Map<?,?> forgot(@Valid @RequestBody EmailResource r) { return Map.of("challengeId", auth.request(r.email(), ChallengePurpose.RESET)); }
    @PostMapping("/reset") Map<?,?> reset(@Valid @RequestBody ResetResource r) {
        auth.verify(r.challengeId(), r.code(), ChallengePurpose.RESET, r.password()); return messages.body("auth.password_updated");
    }
    @PostMapping("/login") Map<?,?> login(@Valid @RequestBody CredentialsResource r, HttpServletRequest req, HttpServletResponse res) {
        return session(req, res, auth.login(r.email(), r.password()));
    }
    @PostMapping("/code") Map<?,?> code(@Valid @RequestBody EmailResource r) { return Map.of("challengeId", auth.requestLoginCode(r.email())); }
    @PostMapping("/code/verify") Map<?,?> codeVerify(@Valid @RequestBody VerifyResource r, HttpServletRequest req, HttpServletResponse res) {
        return session(req, res, auth.loginWithCode(r.challengeId(), r.code()));
    }
    Map<?,?> session(HttpServletRequest req, HttpServletResponse res, String token) {
        if ("mobile".equals(req.getHeader("X-UPCX-Client"))) return Map.of("token", token);
        res.addHeader("Set-Cookie", cookie(token, 43200));
        return messages.body("auth.signed_in");
    }
    @GetMapping("/me") Map<?,?> me(HttpServletRequest req) {
        var student = auth.current(SessionCredentials.token(req));
        return StudentProfileAssembler.toResource(student, terms.accepted(student.id()));
    }
    @PostMapping("/logout") Map<?,?> logout(HttpServletRequest req, HttpServletResponse res) {
        auth.logout(SessionCredentials.token(req)); res.addHeader("Set-Cookie", cookie("", 0)); return messages.body("auth.signed_out");
    }
    String cookie(String token, long age) { return SessionCredentials.cookie(token, age, secure); }
}
