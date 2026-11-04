package pe.edu.upc.upcx.support.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.GuestSupportRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;
import pe.edu.upc.upcx.support.application.internal.ReportCommandService;
import pe.edu.upc.upcx.support.application.internal.StudentReportCommandService;
import pe.edu.upc.upcx.support.application.internal.SupportTicketService;
import pe.edu.upc.upcx.support.interfaces.rest.resources.ReportResource;
import pe.edu.upc.upcx.support.interfaces.rest.resources.StudentReportResource;
import pe.edu.upc.upcx.support.interfaces.rest.resources.SupportTicketResource;
import pe.edu.upc.upcx.support.interfaces.rest.resources.GuestSupportResource;

@RestController
@RequestMapping("/api")
public class SupportController {
    private final IamContextFacade iam;
    private final ReportCommandService reports;
    private final StudentReportCommandService studentReports;
    private final SupportTicketService tickets;
    private final StudentRateLimiter limits;
    private final GuestSupportRateLimiter guests;

    public SupportController(IamContextFacade iam, ReportCommandService reports, StudentReportCommandService studentReports, SupportTicketService tickets,
        StudentRateLimiter limits, GuestSupportRateLimiter guests) {
        this.iam = iam; this.reports = reports; this.studentReports = studentReports; this.tickets = tickets; this.limits = limits; this.guests = guests;
    }

    @PostMapping("/listings/{id}/reports") Object report(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ReportResource body) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.REPORTS);
        return reports.create(student, id, body.reason(), body.detail());
    }

    @PostMapping("/students/{id}/reports") Object reportStudent(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody StudentReportResource body) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.REPORTS);
        return studentReports.create(student, id, body.reason(), body.detail(), body.conversationId(), body.messageId());
    }

    @PostMapping("/support") Object support(HttpServletRequest req, @Valid @RequestBody SupportTicketResource body) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.SUPPORT);
        return tickets.create(student, body.subject(), body.body());
    }

    @PostMapping("/support/guest")
    @ResponseStatus(HttpStatus.CREATED)
    Object guest(HttpServletRequest req, HttpServletResponse res, @Valid @RequestBody GuestSupportResource body) {
        guests.require(req.getRemoteAddr());
        res.setHeader("Cache-Control", "no-store");
        return tickets.createGuest(body.email(), body.subject(), body.body());
    }

    @GetMapping("/me/support") Object own(HttpServletRequest req, HttpServletResponse res,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = tickets.own(iam.currentStudentId(req), new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        res.setHeader("Cache-Control", "no-store");
        return result.items();
    }
}
