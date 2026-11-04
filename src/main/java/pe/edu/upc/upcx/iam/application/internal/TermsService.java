package pe.edu.upc.upcx.iam.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.CurrentTerms;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.TermsAcceptanceRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@Service
public class TermsService {
    private final TermsAcceptanceRepository acceptances;

    public TermsService(TermsAcceptanceRepository acceptances) { this.acceptances = acceptances; }

    public boolean accepted(UUID student) { return acceptances.hasAccepted(student, CurrentTerms.VERSION); }

    /** The client says which text it showed, so an outdated one cannot accept terms its owner never read. */
    public void accept(UUID student, String version) {
        if (!CurrentTerms.is(version)) throw DomainException.conflict("terms.version_outdated");
        acceptances.accept(student, version);
    }

    public void requireAccepted(UUID student) {
        if (!accepted(student)) throw DomainException.forbidden("terms.acceptance_required");
    }
}
