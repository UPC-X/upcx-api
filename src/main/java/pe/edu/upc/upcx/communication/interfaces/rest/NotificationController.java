package pe.edu.upc.upcx.communication.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.communication.application.internal.NotificationService;
import pe.edu.upc.upcx.communication.interfaces.rest.resources.NotificationsReadResource;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api/me")
public class NotificationController {
    private final IamContextFacade iam;
    private final NotificationService notifications;
    private final Messages messages;
    public NotificationController(IamContextFacade iam, NotificationService notifications, Messages messages) {
        this.iam = iam; this.notifications = notifications; this.messages = messages;
    }
    @GetMapping("/notifications") Object notifications(HttpServletRequest req, HttpServletResponse res,
        @RequestParam(defaultValue="false") boolean unread, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = notifications.list(iam.currentStudentId(req), unread, new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        return result.items();
    }
    @PostMapping("/notifications/read") Object read(HttpServletRequest req, @Valid @RequestBody(required=false) NotificationsReadResource body) {
        notifications.markRead(iam.currentStudentId(req), body == null ? null : body.ids());
        return messages.body("notifications.read");
    }
    @GetMapping("/summary") Object summary(HttpServletRequest req) { return notifications.summary(iam.currentStudentId(req)); }
}
