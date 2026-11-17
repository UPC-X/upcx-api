package pe.edu.upc.upcx.transactions.application.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository.DealReference;

/**
 * Cancels agreed deals that nobody confirmed a week after their meeting (or, without one, after both agreed), so a forgotten deal does not hold a listing
 * reserved forever. Each deal expires in its own transaction and, like every other step, locks the listing before the
 * deal. Both participants are told; a deal that fails to expire is left for the next run.
 */
@Service
public class DealExpiryService {
    private static final Logger log = LoggerFactory.getLogger(DealExpiryService.class);
    private final CommunicationContextFacade communication;
    private final MarketplaceContextFacade marketplace;
    private final DealRepository deals;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final Duration graceTime;

    public DealExpiryService(CommunicationContextFacade communication, MarketplaceContextFacade marketplace, DealRepository deals,
                             ApplicationEventPublisher events, PlatformTransactionManager transactionManager,
                             @Value("${upcx.deals.expiry-grace:7d}") Duration graceTime) {
        this.communication = communication; this.marketplace = marketplace; this.deals = deals; this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.graceTime = graceTime;
    }

    /** Returns how many deals this run cancelled. */
    public int expireOverdue() {
        var expired = 0;
        for (var candidate : deals.unconfirmedMeetingsBefore(OffsetDateTime.now(ZoneOffset.UTC).minus(graceTime))) {
            try {
                if (Boolean.TRUE.equals(transactions.execute(status -> expire(candidate)))) expired++;
            } catch (RuntimeException e) {
                log.warn("Deal {} could not expire; the next run retries it", candidate.id(), e);
            }
        }
        return expired;
    }

    private boolean expire(DealReference candidate) {
        var conversation = communication.participantsOf(candidate.conversationId());
        marketplace.lockForCoordination(conversation.listingId());
        var deal = deals.findNamedForUpdate(conversation.id(), candidate.id()).orElse(null);
        // A participant may have confirmed or cancelled since the candidates were read.
        if (deal == null || !deal.expire(Instant.now(), graceTime)) return false;
        deals.save(deal);
        marketplace.release(conversation.listingId(), deal.id());
        communication.recordActivity(conversation.id());
        for (var recipient : List.of(conversation.buyerId(), conversation.sellerId())) {
            events.publishEvent(new NotificationRequested(recipient, "deal_expired", conversation.id(), deal.id(), null));
        }
        return true;
    }
}
