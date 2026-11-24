package pe.edu.upc.upcx.communication.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.shared.interfaces.rest.ImageResponses;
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
import pe.edu.upc.upcx.analytics.interfaces.acl.AnalyticsFacts;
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
    private final AnalyticsFacts facts;

    public ConversationController(IamContextFacade iam, ConversationCommandService commands, ConversationQueryService queries, Messages messages, StudentRateLimiter limits,
                                  AnalyticsFacts facts) {
        this.iam = iam; this.commands = commands; this.queries = queries; this.messages = messages;
        this.limits = limits; this.facts = facts;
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
    /** A photo for the conversation; the caption, the retry id and the answered message arrive as text fields next to the file. */
    @PostMapping(value="/conversations/{id}/photos", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> photo(HttpServletRequest req, @PathVariable UUID id, @RequestParam("file") MultipartFile file,
        @RequestParam(required=false) String caption, @RequestParam(required=false) UUID clientId, @RequestParam(required=false) UUID replyTo) {
        var sender = iam.currentStudentWithTerms(req); limits.require(sender, Category.MESSAGES); limits.require(sender, Category.IMAGES);
        var sent = commands.postPhoto(sender, id, file, caption, clientId, replyTo);
        facts.messageCreated(req, sender, sent);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(commands.deliveredMessage(sent));
    }
    /** A voice note recorded in the app; its length in milliseconds, the retry id and the answered message go next to the file. */
    @PostMapping(value="/conversations/{id}/voice-notes", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> voice(HttpServletRequest req, @PathVariable UUID id, @RequestParam("file") MultipartFile file,
        @RequestParam int durationMs, @RequestParam(required=false) UUID clientId, @RequestParam(required=false) UUID replyTo) {
        var sender = iam.currentStudentWithTerms(req); limits.require(sender, Category.MESSAGES); limits.require(sender, Category.IMAGES);
        var sent = commands.postVoice(sender, id, file, durationMs, clientId, replyTo);
        facts.messageCreated(req, sender, sent);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(commands.deliveredMessage(sent));
    }
    @GetMapping("/messages/{id}/voice") ResponseEntity<InputStreamResource> voice(HttpServletRequest req, @PathVariable UUID id) {
        var voice = commands.voice(iam.currentStudentId(req), id);
        return ImageResponses.image(voice.stream(), voice.length(), voice.contentType(), true);
    }
    @GetMapping("/messages/{id}/photo") ResponseEntity<InputStreamResource> photo(HttpServletRequest req, @PathVariable UUID id) {
        var photo = commands.photo(iam.currentStudentId(req), id);
        return ImageResponses.image(photo.stream(), photo.length(), photo.contentType(), true);
    }
    @PostMapping("/conversations/{id}/read") Object read(HttpServletRequest req, @PathVariable UUID id) {
        commands.markRead(iam.currentStudentId(req), id); return messages.body("conversation.read");
    }
    @PostMapping("/conversations/{id}/messages") Object message(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody MessageResource resource,
        @RequestParam(name="return", defaultValue="conversation") String returns) {
        if (!java.util.List.of("conversation", "message").contains(returns)) throw pe.edu.upc.upcx.shared.domain.exceptions.DomainException.invalid("request.invalid_fields");
        var sender = iam.currentStudentWithTerms(req); limits.require(sender, Category.MESSAGES);
        var sent = commands.post(sender, id, resource.content(), resource.clientId(), resource.replyTo());
        facts.messageCreated(req, sender, sent);
        return "message".equals(returns) ? commands.deliveredMessage(sent) : queries.detail(sender, id);
    }
}
