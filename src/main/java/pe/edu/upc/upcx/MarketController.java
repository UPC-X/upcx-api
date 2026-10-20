package pe.edu.upc.upcx;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class MarketController {
    final Marketplace market; final AuthService auth;
    MarketController(Marketplace market, AuthService auth) { this.market=market; this.auth=auth; }
    record ListingInput(@NotBlank @Size(max=100) String title, @NotBlank @Size(max=2000) String description,
        @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
        @NotBlank String campus, @NotBlank String category, @Size(max=20) String condition, UUID imageId,
        @Size(max=5) List<@NotNull UUID> imageIds, @Pattern(regexp="product|service|tutoring") String type, Boolean continuous) {}
    record StatusInput(@NotBlank @Pattern(regexp="available|paused|sold") String status) {}
    record ProfileInput(@NotBlank @Size(max=80) String name, @Size(max=30) String campus, @Size(max=80) String career,
        @Size(max=20) String cycle, @NotBlank @Pattern(regexp="es|en") String language,
        @Pattern(regexp="|[0-9+ ]{6,20}") String paymentPhone) {}
    record MessageInput(@NotBlank @Size(max=2000) String content) {}
    record DealInput(@NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
        @NotBlank String campus, @NotBlank @Size(max=200) String meetingPoint, @NotNull OffsetDateTime meetingAt) {}
    record ReviewInput(@Min(1) @Max(5) int rating, @NotBlank @Size(max=1000) String comment) {}
    @GetMapping("/listings") Object listings(HttpServletRequest req, HttpServletResponse res, @RequestParam(defaultValue="") String q,
        @RequestParam(defaultValue="") String campus, @RequestParam(defaultValue="") String category,
        @RequestParam(defaultValue="") String condition, @RequestParam(defaultValue="") String type,
        @RequestParam(name="min_price", required=false) BigDecimal minPrice, @RequestParam(name="max_price", required=false) BigDecimal maxPrice,
        @RequestParam(defaultValue="recent") String sort, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        auth.current(req);
        var found = market.search(q,campus,category,condition,type,minPrice,maxPrice,sort,limit,offset);
        res.setHeader("X-Total-Count", String.valueOf(found.total()));
        return found.items();
    }
    @GetMapping("/meta") Object meta() { return market.meta(); }
    @PostMapping("/listings") Object publish(HttpServletRequest req, @Valid @RequestBody ListingInput input) { return market.publish(auth.current(req).id(), input); }
    @PutMapping("/me/profile") Object profile(HttpServletRequest req, @Valid @RequestBody ProfileInput input) { return market.updateProfile(auth.current(req).id(), input); }
    @GetMapping("/listings/{id}") Object listing(HttpServletRequest req, @PathVariable UUID id) { return market.listing(auth.current(req).id(),id); }
    @GetMapping("/me/listings") Object ownListings(HttpServletRequest req, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return market.ownListings(auth.current(req).id(),limit,offset);
    }
    @PutMapping("/listings/{id}") Object updateListing(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ListingInput input) { return market.updateListing(auth.current(req).id(),id,input); }
    @DeleteMapping("/listings/{id}") Object withdrawListing(HttpServletRequest req, @PathVariable UUID id) { return market.withdrawListing(auth.current(req).id(),id); }
    @PutMapping("/listings/{id}/status") Object listingStatus(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody StatusInput input) {
        return market.changeStatus(auth.current(req).id(),id,input.status());
    }
    @GetMapping("/me/favorites") Object favorites(HttpServletRequest req, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return market.favorites(auth.current(req).id(),limit,offset);
    }
    @PutMapping("/me/favorites/{id}") Object favorite(HttpServletRequest req, @PathVariable UUID id) { return market.favorite(auth.current(req).id(),id); }
    @DeleteMapping("/me/favorites/{id}") Object unfavorite(HttpServletRequest req, @PathVariable UUID id) {
        market.unfavorite(auth.current(req).id(),id); return Map.of("message","Aviso retirado de favoritos.");
    }
    @GetMapping("/me/history") Object history(HttpServletRequest req, @RequestParam(defaultValue="buying") String role,
        @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return market.history(auth.current(req).id(),role,limit,offset);
    }
    @GetMapping("/students/{id}") Object studentProfile(HttpServletRequest req, @PathVariable UUID id, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        auth.current(req); return market.studentProfile(id,limit,offset);
    }
    @PostMapping("/listings/{id}/contact") Object contact(HttpServletRequest req, @PathVariable UUID id) { return market.contact(auth.current(req).id(),id); }
    @GetMapping("/conversations") Object conversations(HttpServletRequest req, @RequestParam(defaultValue="100") int limit, @RequestParam(defaultValue="0") int offset) {
        return market.conversations(auth.current(req).id(),limit,offset);
    }
    @GetMapping("/conversations/{id}") Object conversation(HttpServletRequest req, @PathVariable UUID id) { return market.detail(auth.current(req).id(),id); }
    @PostMapping("/conversations/{id}/read") Object read(HttpServletRequest req, @PathVariable UUID id) {
        market.markRead(auth.current(req).id(),id); return Map.of("message","Conversación marcada como leída.");
    }
    @PostMapping("/conversations/{id}/messages") Object message(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody MessageInput input) {
        var user = auth.current(req).id(); market.message(user,id,input.content()); return market.detail(user,id);
    }
    @PostMapping("/conversations/{id}/deal") Object deal(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody DealInput input) { return market.propose(auth.current(req).id(),id,input); }
    @PutMapping("/conversations/{id}/deal") Object updateDeal(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody DealInput input) { return market.updateDeal(auth.current(req).id(),id,input); }
    @PostMapping("/conversations/{id}/deal/{action}") Object transition(HttpServletRequest req, @PathVariable UUID id, @PathVariable String action) { return market.transition(auth.current(req).id(),id,action); }
    @PostMapping("/conversations/{id}/reviews") Object review(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody ReviewInput input) {
        var user=auth.current(req).id(); market.review(user,id,input.rating(),input.comment()); return market.detail(user,id);
    }
}
