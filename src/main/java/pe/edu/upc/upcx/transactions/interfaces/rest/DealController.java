package pe.edu.upc.upcx.transactions.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.ReviewCommandService;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.DealResource;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.ReviewResource;

/** Deal steps answer with the updated conversation, so both clients redraw the thread from one response. */
@RestController
@RequestMapping("/api/conversations/{id}")
public class DealController {
    private final IamContextFacade iam;
    private final CommunicationContextFacade communication;
    private final DealCommandService deals;
    private final ReviewCommandService reviews;

    public DealController(IamContextFacade iam, CommunicationContextFacade communication, DealCommandService deals, ReviewCommandService reviews) {
        this.iam = iam; this.communication = communication; this.deals = deals; this.reviews = reviews;
    }

    @PostMapping("/deal") Object propose(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody DealResource resource) {
        var student = iam.currentStudentId(req); deals.propose(student, id, resource.toTerms()); return communication.detail(student, id);
    }
    @PutMapping("/deal") Object revise(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody DealResource resource) {
        var student = iam.currentStudentId(req); deals.revise(student, id, resource.toTerms()); return communication.detail(student, id);
    }
    @PostMapping("/deal/{action}") Object transition(HttpServletRequest req, @PathVariable UUID id, @PathVariable String action) {
        var student = iam.currentStudentId(req); deals.transition(student, id, action); return communication.detail(student, id);
    }
    @PostMapping("/reviews") Object review(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ReviewResource resource) {
        var student = iam.currentStudentId(req); reviews.review(student, id, resource.rating(), resource.comment()); return communication.detail(student, id);
    }
}
