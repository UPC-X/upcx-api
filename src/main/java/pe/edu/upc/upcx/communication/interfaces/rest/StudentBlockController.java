package pe.edu.upc.upcx.communication.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.communication.application.internal.StudentBlockService;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api")
public class StudentBlockController {
    private final IamContextFacade iam;
    private final StudentBlockService blocks;
    private final Messages messages;

    public StudentBlockController(IamContextFacade iam, StudentBlockService blocks, Messages messages) {
        this.iam = iam; this.blocks = blocks; this.messages = messages;
    }

    @PostMapping("/students/{id}/block") Object block(HttpServletRequest req, @PathVariable UUID id) {
        blocks.block(iam.currentStudentId(req), id); return messages.body("block.added");
    }
    @DeleteMapping("/students/{id}/block") Object unblock(HttpServletRequest req, @PathVariable UUID id) {
        blocks.unblock(iam.currentStudentId(req), id); return messages.body("block.removed");
    }
    @GetMapping("/me/blocks") Object own(HttpServletRequest req, HttpServletResponse res,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = blocks.blockedBy(iam.currentStudentId(req), new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        res.setHeader("Cache-Control", "no-store");
        return result.items();
    }
}
