package pe.edu.upc.upcx.transactions.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Objects;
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
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.DealAcceptanceResource;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.DealCancellationResource;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.DealResource;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.DealStepResource;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.ReviewResource;

/**
 * Deal steps answer with the updated conversation, so both clients redraw the thread from one response. Steps name
 * their deal with {@code dealId}; clients that send no body act on the conversation's only deal.
 */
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
        var student = iam.currentStudentWithTerms(req); deals.propose(student, id, resource.toTerms()); return communication.detail(student, id);
    }
    @PutMapping("/deal") Object revise(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody DealResource resource) {
        var student = iam.currentStudentWithTerms(req); deals.revise(student, id, resource.dealId(), resource.toTerms()); return communication.detail(student, id);
    }
    @PostMapping("/deal/accept") Object accept(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody(required=false) DealAcceptanceResource resource) {
        var step = Objects.requireNonNullElse(resource, DealAcceptanceResource.NONE);
        var student = iam.currentStudentWithTerms(req); deals.accept(student, id, step.dealId(), step.revision()); return communication.detail(student, id);
    }
    @PostMapping("/deal/confirm") Object confirm(HttpServletRequest req, @PathVariable UUID id, @RequestBody(required=false) DealStepResource resource) {
        var step = Objects.requireNonNullElse(resource, DealStepResource.NONE);
        var student = iam.currentStudentId(req); deals.confirm(student, id, step.dealId()); return communication.detail(student, id);
    }
    @PostMapping("/deal/cancel") Object cancel(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody(required=false) DealCancellationResource resource) {
        var step = Objects.requireNonNullElse(resource, DealCancellationResource.NONE);
        var student = iam.currentStudentId(req); deals.cancel(student, id, step.dealId(), step.reason()); return communication.detail(student, id);
    }
    @PostMapping("/deal/no-show") Object reportNoShow(HttpServletRequest req, @PathVariable UUID id, @RequestBody(required=false) DealStepResource resource) {
        var step = Objects.requireNonNullElse(resource, DealStepResource.NONE);
        var student = iam.currentStudentId(req); deals.reportNoShow(student, id, step.dealId()); return communication.detail(student, id);
    }
    @PostMapping("/reviews") Object review(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ReviewResource resource) {
        var student = iam.currentStudentWithTerms(req); reviews.review(student, id, resource.dealId(), resource.rating(), resource.comment()); return communication.detail(student, id);
    }
}
