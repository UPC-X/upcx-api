package pe.edu.upc.upcx.iam.interfaces.acl;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.interfaces.rest.SessionCredentials;

/** What the other contexts need from IAM: who is calling. */
@Service
public class IamContextFacade {
    private final AuthService auth;

    public IamContextFacade(AuthService auth) { this.auth = auth; }

    /** The verified student whose session the request carries, or 401. */
    public UUID currentStudentId(HttpServletRequest request) { return auth.current(SessionCredentials.token(request)).id(); }
}
