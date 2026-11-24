package pe.edu.upc.upcx.marketplace.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.analytics.interfaces.acl.AnalyticsFacts;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingQueryService;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.marketplace.interfaces.rest.resources.ListingStatusResource;
import pe.edu.upc.upcx.marketplace.interfaces.rest.resources.SaveListingResource;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

@RestController
@RequestMapping("/api")
public class ListingController {
    private final IamContextFacade iam;
    private final ListingCommandService commands;
    private final ListingQueryService queries;
    private final AnalyticsFacts facts;

    public ListingController(IamContextFacade iam, ListingCommandService commands, ListingQueryService queries, AnalyticsFacts facts) {
        this.iam = iam; this.commands = commands; this.queries = queries; this.facts = facts;
    }

    @GetMapping("/listings") Object listings(HttpServletRequest req, HttpServletResponse res, @RequestParam(defaultValue="") String q,
        @RequestParam(defaultValue="") String campus, @RequestParam(defaultValue="") String category,
        @RequestParam(defaultValue="") String condition, @RequestParam(defaultValue="") String type,
        @RequestParam(name="min_price", required=false) BigDecimal minPrice, @RequestParam(name="max_price", required=false) BigDecimal maxPrice,
        @RequestParam(defaultValue="recent") String sort, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset,
        @RequestParam(name="seller_id", required=false) UUID sellerId) {
        var viewer = iam.currentStudentId(req);
        var found = queries.search(viewer, new SearchListingsQuery(q, campus, category, condition, type, minPrice, maxPrice, sort, new Pagination(limit, offset)), sellerId);
        res.setHeader("X-Total-Count", String.valueOf(found.total()));
        return found.items();
    }
    @GetMapping("/meta") Object meta(HttpServletResponse res) {
        res.setHeader("Cache-Control", "public, max-age=3600");
        res.addHeader("Vary", "Accept-Language");
        return queries.meta();
    }
    @PostMapping("/listings") Object publish(HttpServletRequest req, @Valid @RequestBody SaveListingResource resource) {
        var seller = iam.currentStudentWithTerms(req);
        var id = commands.publish(seller, resource.toCommand());
        facts.listingPublished(req, seller, id);
        return queries.published(id);
    }
    @GetMapping("/listings/{id}") Object listing(HttpServletRequest req, @PathVariable UUID id) { return queries.listing(iam.currentStudentId(req), id); }
    @GetMapping("/me/listings") Object ownListings(HttpServletRequest req, HttpServletResponse res,
        @RequestParam(defaultValue="") String status, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        var result = queries.ownPage(iam.currentStudentId(req), status, new Pagination(limit, offset));
        res.setHeader("X-Total-Count", String.valueOf(result.total()));
        return result.items();
    }
    @PutMapping("/listings/{id}") Object update(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody SaveListingResource resource) {
        var seller = iam.currentStudentWithTerms(req); commands.update(seller, id, resource.toCommand()); return queries.listing(seller, id);
    }
    @DeleteMapping("/listings/{id}") Object withdraw(HttpServletRequest req, @PathVariable UUID id) {
        var seller = iam.currentStudentId(req); commands.withdraw(seller, id); return queries.listing(seller, id);
    }
    @PutMapping("/listings/{id}/status") Object status(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ListingStatusResource resource) {
        var seller = iam.currentStudentId(req); commands.changeStatus(seller, id, resource.status()); return queries.listing(seller, id);
    }
}
