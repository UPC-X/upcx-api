package pe.edu.upc.upcx.transactions.application.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.communication.interfaces.acl.ConversationParticipants;
import pe.edu.upc.upcx.marketplace.interfaces.acl.ListingAvailability;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Deal;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.Participant;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;

/**
 * Every step locks the listing before the deal, so all deals competing for one listing serialize on it. Each step
 * names the deal it acts on; a conversation keeps one open deal at a time and the closed ones as history.
 */
@Service
public class DealCommandService {
    private final CommunicationContextFacade communication;
    private final MarketplaceContextFacade marketplace;
    private final DealRepository deals;
    private final ApplicationEventPublisher events;
    private final int maxUnsuccessful;
    private final Duration noShowWait;

    public DealCommandService(CommunicationContextFacade communication, MarketplaceContextFacade marketplace, DealRepository deals, ApplicationEventPublisher events,
                              @Value("${upcx.deals.max-unsuccessful:3}") int maxUnsuccessful,
                              @Value("${upcx.deals.no-show-wait:15m}") Duration noShowWait) {
        this.communication = communication; this.marketplace = marketplace; this.deals = deals;
        this.events = events;
        this.maxUnsuccessful = maxUnsuccessful; this.noShowWait = noShowWait;
    }

    /** A new coordination opens once the previous one closed, until too many fell through in the conversation. */
    @Transactional
    public void propose(UUID student, UUID conversationId, DealTerms terms) {
        var conversation = communication.participants(student, conversationId);
        communication.requireContactOpen(conversation);
        var listing = marketplace.lockForCoordination(conversation.listingId());
        if (deals.hasActive(conversationId)) throw DomainException.conflict("deal.exists");
        if (!listing.isAvailable()) throw DomainException.conflict("listing.unavailable");
        if (deals.countUnsuccessful(conversationId) >= maxUnsuccessful) throw DomainException.conflict("deal.attempts_exhausted");
        terms.requireFitFor(listing.campus(), Instant.now());
        var deal = Deal.propose(conversationId, participant(conversation, student), terms);
        deals.insert(deal);
        communication.recordActivity(conversationId);
        notifyOther(student, conversation, deal, "deal_proposed");
    }

    @Transactional
    public void revise(UUID student, UUID conversationId, UUID dealId, DealTerms terms) {
        var step = start(student, conversationId, dealId);
        communication.requireContactOpen(step.conversation());
        var deal = step.deal();
        deal.ensureRevisable();
        if (!step.listing().isAvailable() && !step.listing().isReservedFor(deal.id())) throw DomainException.conflict("deal.listing_taken");
        terms.requireFitFor(step.listing().campus(), Instant.now());
        deal.revise(terms, step.participant());
        deals.save(deal);
        // New terms need a new acceptance, so a reservation this deal held is given back.
        marketplace.release(step.listing().id(), deal.id());
        communication.recordActivity(conversationId);
        notifyOther(student, step.conversation(), deal, "deal_revised");
    }

    /** The revision a participant's screen shows, if given, must still be the deal's. */
    @Transactional
    public void accept(UUID student, UUID conversationId, UUID dealId, Integer revision) {
        var step = start(student, conversationId, dealId);
        communication.requireContactOpen(step.conversation());
        var deal = step.deal();
        deal.ensureAwaitingAcceptance();
        deal.ensureRevision(revision);
        if (!step.listing().isAvailable()) throw DomainException.conflict("deal.reserved_elsewhere");
        var agreed = deal.accept(step.participant(), Instant.now());
        deals.save(deal);
        if (agreed) marketplace.reserve(step.listing().id(), deal.id());
        communication.recordActivity(conversationId);
        if (agreed) notifyOther(student, step.conversation(), deal, "deal_agreed");
    }

    @Transactional
    public void confirm(UUID student, UUID conversationId, UUID dealId) {
        var step = start(student, conversationId, dealId);
        var deal = step.deal();
        deal.ensureAgreed();
        if (!step.listing().isCommittedTo(deal.id())) throw DomainException.forbidden("access.not_yours");
        var completed = deal.confirmDelivery(step.participant());
        deals.save(deal);
        if (completed) marketplace.completeSale(step.listing().id(), deal.id());
        communication.recordActivity(conversationId);
        if (completed) notifyOther(student, step.conversation(), deal, "deal_completed");
    }

    /** Cancelling a cancelled deal changes nothing. */
    @Transactional
    public void cancel(UUID student, UUID conversationId, UUID dealId, String reason) {
        var step = start(student, conversationId, dealId);
        var deal = step.deal();
        if (!deal.cancel(step.participant(), reason)) return;
        deals.save(deal);
        marketplace.release(step.listing().id(), deal.id());
        communication.recordActivity(conversationId);
        notifyOther(student, step.conversation(), deal, "deal_cancelled");
    }

    @Transactional
    public void reportNoShow(UUID student, UUID conversationId, UUID dealId) {
        var step = start(student, conversationId, dealId);
        var deal = step.deal();
        deal.reportNoShow(step.participant(), Instant.now(), noShowWait);
        deals.save(deal);
        marketplace.release(step.listing().id(), deal.id());
        communication.recordActivity(conversationId);
        notifyOther(student, step.conversation(), deal, "deal_no_show");
    }

    private void notifyOther(UUID actor, ConversationParticipants conversation, Deal deal, String kind) {
        var recipient = conversation.isBuyer(actor) ? conversation.sellerId() : conversation.buyerId();
        events.publishEvent(new NotificationRequested(recipient, kind, conversation.id(), deal.id(), actor));
    }

    private record Step(Participant participant, ListingAvailability listing, Deal deal, ConversationParticipants conversation) {}

    private Step start(UUID student, UUID conversationId, UUID dealId) {
        var conversation = communication.participants(student, conversationId);
        var listing = marketplace.lockForCoordination(conversation.listingId());
        var deal = deals.findNamedForUpdate(conversationId, dealId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        return new Step(participant(conversation, student), listing, deal, conversation);
    }

    private static Participant participant(ConversationParticipants conversation, UUID student) {
        return new Participant(student, conversation.isBuyer(student));
    }
}
