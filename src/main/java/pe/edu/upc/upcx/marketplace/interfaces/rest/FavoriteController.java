package pe.edu.upc.upcx.marketplace.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingQueryService;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@RestController
@RequestMapping("/api/me/favorites")
public class FavoriteController {
    private final IamContextFacade iam;
    private final ListingCommandService commands;
    private final ListingQueryService queries;
    private final Messages messages;

    public FavoriteController(IamContextFacade iam, ListingCommandService commands, ListingQueryService queries, Messages messages) {
        this.iam = iam; this.commands = commands; this.queries = queries; this.messages = messages;
    }

    @GetMapping Object favorites(HttpServletRequest req, HttpServletResponse res, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = queries.favoritesPage(iam.currentStudentId(req), new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        return result.items();
    }
    @PutMapping("/{id}") Object favorite(HttpServletRequest req, @PathVariable UUID id) {
        var student = iam.currentStudentId(req); commands.favorite(student, id); return queries.listing(student, id);
    }
    @DeleteMapping("/{id}") Object unfavorite(HttpServletRequest req, @PathVariable UUID id) {
        commands.unfavorite(iam.currentStudentId(req), id); return messages.body("favorites.removed");
    }
}
