package pe.edu.upc.upcx.iam.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.application.internal.ProfileService;
import pe.edu.upc.upcx.iam.application.internal.TermsService;
import pe.edu.upc.upcx.iam.interfaces.rest.resources.ProfileResource;
import pe.edu.upc.upcx.iam.interfaces.rest.transform.StudentProfileAssembler;

@RestController
@RequestMapping("/api/me/profile")
public class ProfileController {
    private final AuthService auth;
    private final ProfileService profiles;
    private final TermsService terms;

    public ProfileController(AuthService auth, ProfileService profiles, TermsService terms) { this.auth = auth; this.profiles = profiles; this.terms = terms; }

    @PutMapping Object update(HttpServletRequest req, @Valid @RequestBody ProfileResource resource) {
        var student = auth.current(SessionCredentials.token(req)).id();
        return StudentProfileAssembler.toResource(profiles.update(student, resource.toCommand()), terms.accepted(student));
    }
}
