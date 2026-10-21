package pe.edu.upc.upcx.transactions.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.transactions.application.internal.ReputationQueryService;

@RestController
@RequestMapping("/api")
public class ReputationController {
    private final IamContextFacade iam;
    private final ReputationQueryService reputation;

    public ReputationController(IamContextFacade iam, ReputationQueryService reputation) { this.iam = iam; this.reputation = reputation; }

    @GetMapping("/students/{id}") Object studentProfile(HttpServletRequest req, @PathVariable UUID id,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        iam.currentStudentId(req);
        return reputation.studentProfile(id, new Pagination(limit, offset));
    }
    @GetMapping("/me/history") Object history(HttpServletRequest req, @RequestParam(defaultValue="buying") String role,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return reputation.history(iam.currentStudentId(req), role, new Pagination(limit, offset));
    }
}
