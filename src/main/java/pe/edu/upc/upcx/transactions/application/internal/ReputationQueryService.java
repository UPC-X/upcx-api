package pe.edu.upc.upcx.transactions.application.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.ReputationQueryRepository;

@Service
public class ReputationQueryService {
    private final ReputationQueryRepository reputation;
    private final CommunicationContextFacade communication;

    public ReputationQueryService(ReputationQueryRepository reputation, CommunicationContextFacade communication) {
        this.reputation = reputation; this.communication = communication;
    }

    /** The public profile: the student's sales, average rating and the reviews they received. */
    public Map<String,Object> studentProfile(UUID id, Pagination page) { return reputation.profile(id, page); }

    /** The public profile as a student sees it: it also says whether that student blocked them, never the opposite. */
    public Map<String,Object> studentProfile(UUID viewer, UUID id, Pagination page) {
        var profile = studentProfile(id, page);
        profile.put("blocked_by_me", communication.hasBlocked(viewer, id));
        return profile;
    }

    /** Completed deals of the student, as buyer or as seller. */
    public List<Map<String,Object>> history(UUID student, String role, Pagination page) {
        if (!List.of("buying", "selling").contains(role)) throw DomainException.invalid("history.role_invalid");
        return reputation.history(student, "buying".equals(role), page);
    }
}
