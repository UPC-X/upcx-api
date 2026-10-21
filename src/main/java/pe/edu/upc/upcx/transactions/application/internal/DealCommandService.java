package pe.edu.upc.upcx.transactions.application.internal;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Deal;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealAction;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;

/** Every step locks the listing before the deal, so all deals competing for one listing serialize on it. */
@Service
public class DealCommandService {
    private final CommunicationContextFacade communication;
    private final MarketplaceContextFacade marketplace;
    private final DealRepository deals;

    public DealCommandService(CommunicationContextFacade communication, MarketplaceContextFacade marketplace, DealRepository deals) {
        this.communication = communication; this.marketplace = marketplace; this.deals = deals;
    }

    @Transactional
    public void propose(UUID student, UUID conversationId, DealTerms terms) {
        var conversation = communication.participants(student, conversationId);
        var listing = marketplace.lockForCoordination(conversation.listingId());
        if (!listing.isAvailable()) throw DomainException.conflict("listing.unavailable");
        terms.requireFitFor(listing.campus(), Instant.now());
        if (deals.existsFor(conversationId)) throw DomainException.conflict("deal.exists");
        deals.insert(Deal.propose(conversationId, student, conversation.isBuyer(student), terms));
        communication.recordActivity(conversationId);
    }

    @Transactional
    public void revise(UUID student, UUID conversationId, DealTerms terms) {
        var conversation = communication.participants(student, conversationId);
        var listing = marketplace.lockForCoordination(conversation.listingId());
        var deal = locked(conversationId);
        deal.ensureRevisable();
        if (!listing.isAvailable() && !listing.isReservedFor(deal.id())) throw DomainException.conflict("deal.listing_taken");
        terms.requireFitFor(listing.campus(), Instant.now());
        deal.revise(terms, conversation.isBuyer(student));
        deals.save(deal);
        // New terms need a new acceptance, so a reservation this deal held is given back.
        marketplace.release(listing.id(), deal.id());
        communication.recordActivity(conversationId);
    }

    @Transactional
    public void transition(UUID student, UUID conversationId, String action) {
        var conversation = communication.participants(student, conversationId);
        var listing = marketplace.lockForCoordination(conversation.listingId());
        var deal = locked(conversationId);
        var buyer = conversation.isBuyer(student);
        switch (DealAction.of(action)) {
            case CANCEL -> {
                deal.cancel();
                deals.save(deal);
                marketplace.release(listing.id(), deal.id());
            }
            case ACCEPT -> {
                deal.ensureAwaitingAcceptance();
                if (!listing.isAvailable()) throw DomainException.conflict("deal.reserved_elsewhere");
                var agreed = deal.accept(buyer, Instant.now());
                deals.save(deal);
                if (agreed) marketplace.reserve(listing.id(), deal.id());
            }
            case CONFIRM -> {
                deal.ensureAgreed();
                if (!listing.isHeldBy(deal.id())) throw DomainException.forbidden("access.not_yours");
                var completed = deal.confirmDelivery(buyer);
                deals.save(deal);
                if (completed) marketplace.completeSale(listing.id(), deal.id());
            }
        }
        communication.recordActivity(conversationId);
    }

    private Deal locked(UUID conversationId) {
        return deals.findByConversationForUpdate(conversationId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
    }
}
