package pe.edu.upc.upcx.iam.interfaces.acl;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;
import pe.edu.upc.upcx.iam.interfaces.rest.SessionCredentials;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** What the other contexts need from IAM: who is calling, whether an account is active, and how to reach a mailbox. */
@Service
public class IamContextFacade {
    private final AuthService auth;
    private final StudentRepository students;
    private final OtpMailer mail;

    public IamContextFacade(AuthService auth, StudentRepository students, OtpMailer mail) {
        this.auth = auth; this.students = students; this.mail = mail;
    }

    /** The verified student whose session the request carries, or 401. */
    public UUID currentStudentId(HttpServletRequest request) { return auth.current(SessionCredentials.token(request)).id(); }

    public void requireVerifiedStudent(UUID id) {
        if (!students.existsVerified(id)) throw DomainException.notFound("resource.not_found");
    }

    /** A plain-text message through the same providers as the codes; it fails with a 503 when none of them takes it. */
    public void sendMail(String key, String recipient, String subject, String text) { mail.deliver(key, recipient, subject, text); }
}
