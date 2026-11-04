package pe.edu.upc.upcx.communication.interfaces.rest;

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
import org.springframework.web.context.request.ServletWebRequest;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.communication.interfaces.rest.resources.MessageResource;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;

@RestController
@RequestMapping("/api")
public class ConversationController {
    private final IamContextFacade iam;
    private final ConversationCommandService commands;
    private final ConversationQueryService queries;
    private final Messages messages;
    private final StudentRateLimiter limits;

    public ConversationController(IamContextFacade iam, ConversationCommandService commands, ConversationQueryService queries, Messages messages, StudentRateLimiter limits) {
        this.iam = iam; this.commands = commands; this.queries = queries; this.messages = messages;
        this.limits = limits;
    }

    @PostMapping("/listings/{id}/contact") Object contact(HttpServletRequest req, @PathVariable UUID id) {
        var buyer = iam.currentStudentWithTerms(req); commands.contact(buyer, id); return queries.opened(id, buyer);
    }
    @GetMapping("/conversations") Object conversations(HttpServletRequest req, HttpServletResponse res,
        @RequestParam(name="listing_id", required=false) UUID listingId, @RequestParam(defaultValue="false") boolean unread,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = queries.inboxPage(iam.currentStudentId(req), listingId, unread, new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        return result.items();
    }
    @GetMapping("/conversations/{id}") Object conversation(HttpServletRequest req, HttpServletResponse res, @PathVariable UUID id,
        @RequestParam(name="include_messages", defaultValue="true") boolean includeMessages) {
        var student = iam.currentStudentId(req);
        if (includeMessages) return queries.detail(student, id, true);
        res.setHeader("Cache-Control", "private, no-cache");
        return queries.poll(student, id, tag -> new ServletWebRequest(req, res).checkNotModified(tag));
    }
    @GetMapping("/conversations/{id}/messages") Object messages(HttpServletRequest req, @PathVariable UUID id,
        @RequestParam(required=false) UUID after, @RequestParam(defaultValue="100") int limit) {
        return queries.messages(iam.currentStudentId(req), id, after, new Pagination(limit, 0));
    }
    @PostMapping("/conversations/{id}/read") Object read(HttpServletRequest req, @PathVariable UUID id) {
        commands.markRead(iam.currentStudentId(req), id); return messages.body("conversation.read");
    }
    @PostMapping("/conversations/{id}/messages") Object message(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody MessageResource resource,
        @RequestParam(name="return", defaultValue="conversation") String returns) {
        if (!java.util.List.of("conversation", "message").contains(returns)) throw pe.edu.upc.upcx.shared.domain.exceptions.DomainException.invalid("request.invalid_fields");
        var sender = iam.currentStudentWithTerms(req); limits.require(sender, Category.MESSAGES);
        var sent = commands.post(sender, id, resource.content(), resource.clientId());
        return "message".equals(returns) ? commands.deliveredMessage(sent) : queries.detail(sender, id);
    }
}
