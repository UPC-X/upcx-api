package pe.edu.upc.upcx.communication.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.communication.interfaces.rest.resources.MessageResource;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api")
public class ConversationController {
    private final IamContextFacade iam;
    private final ConversationCommandService commands;
    private final ConversationQueryService queries;
    private final Messages messages;

    public ConversationController(IamContextFacade iam, ConversationCommandService commands, ConversationQueryService queries, Messages messages) {
        this.iam = iam; this.commands = commands; this.queries = queries; this.messages = messages;
    }

    @PostMapping("/listings/{id}/contact") Object contact(HttpServletRequest req, @PathVariable UUID id) {
        var buyer = iam.currentStudentId(req); commands.contact(buyer, id); return queries.opened(id, buyer);
    }
    @GetMapping("/conversations") Object conversations(HttpServletRequest req, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return queries.inbox(iam.currentStudentId(req), new Pagination(limit, offset));
    }
    @GetMapping("/conversations/{id}") Object conversation(HttpServletRequest req, @PathVariable UUID id) { return queries.detail(iam.currentStudentId(req), id); }
    @PostMapping("/conversations/{id}/read") Object read(HttpServletRequest req, @PathVariable UUID id) {
        commands.markRead(iam.currentStudentId(req), id); return messages.body("conversation.read");
    }
    @PostMapping("/conversations/{id}/messages") Object message(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody MessageResource resource) {
        var sender = iam.currentStudentId(req); commands.post(sender, id, resource.content()); return queries.detail(sender, id);
    }
}
