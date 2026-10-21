package pe.edu.upc.upcx.transactions.application.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.ReputationQueryRepository;

@Service
public class ReputationQueryService {
    private final ReputationQueryRepository reputation;

    public ReputationQueryService(ReputationQueryRepository reputation) { this.reputation = reputation; }

    /** The public profile: the student's sales, average rating and the reviews they received. */
    public Map<String,Object> studentProfile(UUID id, Pagination page) { return reputation.profile(id, page); }

    /** Completed deals of the student, as buyer or as seller. */
    public List<Map<String,Object>> history(UUID student, String role, Pagination page) {
        if (!List.of("buying", "selling").contains(role)) throw DomainException.invalid("history.role_invalid");
        return reputation.history(student, "buying".equals(role), page);
    }
}
