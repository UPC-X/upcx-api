package pe.edu.upc.upcx.transactions.application.internal;

import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.events.NotificationRequested;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.PaymentEvidence;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.PaymentEvidenceRepository;

/**
 * Corrections and answers lock the listing, the deal and then the receipt. Notification foreign keys also touch the
 * deal, so answers follow the same order rather than holding a receipt while waiting for its deal.
 */
@Service
public class PaymentEvidenceCommandService {
    private final CommunicationContextFacade communication;
    private final MarketplaceContextFacade marketplace;
    private final MediaContextFacade media;
    private final DealRepository deals;
    private final PaymentEvidenceRepository evidences;
    private final ApplicationEventPublisher events;

    public PaymentEvidenceCommandService(CommunicationContextFacade communication, MarketplaceContextFacade marketplace, MediaContextFacade media,
                                         DealRepository deals, PaymentEvidenceRepository evidences, ApplicationEventPublisher events) {
        this.communication = communication; this.marketplace = marketplace; this.media = media; this.deals = deals; this.evidences = evidences;
        this.events = events;
    }

    /** A receipt of the agreed deal the request names; with {@code replacesId}, the correction of one the student attached before. */
    @Transactional
    public UUID upload(UUID student, UUID conversationId, UUID dealId, UUID replacesId, PaymentDetails details, MultipartFile file) {
        var conversation = communication.participants(student, conversationId);
        // Match the deal steps' lock order so cancellation and upload cannot race.
        var listing = marketplace.lockForCoordination(conversation.listingId());
        var deal = deals.findNamedForUpdate(conversationId, dealId).orElseThrow(() -> DomainException.conflict("evidence.no_deal"));
        if (!deal.isAgreed()) throw DomainException.conflict("evidence.deal_not_agreed");
        if (!listing.isCommittedTo(deal.id())) throw DomainException.conflict("evidence.reservation_lost");
        if (replacesId != null) {
            evidences.findForUpdate(replacesId).orElseThrow(() -> DomainException.invalid("evidence.replace_invalid"))
                .ensureCorrectableBy(student, deal.id());
        }
        var evidence = PaymentEvidence.attach(conversationId, deal.id(), student, media.storePaymentEvidence(student, file), details, replacesId);
        evidences.insert(evidence);
        communication.recordActivity(conversationId);
        var recipient = conversation.isBuyer(student) ? conversation.sellerId() : conversation.buyerId();
        events.publishEvent(new NotificationRequested(recipient, "payment_evidence_sent", conversationId, deal.id(), student));
        return evidence.id();
    }

    /** The other participant declares the money received, or disputes the receipt with an optional note. */
    @Transactional
    public void review(UUID student, UUID id, boolean received, String note) {
        // Immutable ids can be read before locking; the receipt's mutable state is checked again under its lock.
        var initial = evidences.metadata(id);
        var conversation = communication.participants(student, (UUID) initial.get("conversation_id"));
        marketplace.lockForCoordination(conversation.listingId());
        deals.findNamedForUpdate(conversation.id(), (UUID) initial.get("deal_id"))
            .orElseThrow(() -> DomainException.notFound("resource.not_found"));
        var evidence = evidences.findForUpdate(id).orElseThrow(() -> DomainException.notFound("evidence.not_found"));
        if (received) evidence.declareReceived(student); else evidence.dispute(student, note);
        evidences.saveReview(evidence);
        communication.recordActivity(evidence.conversationId());
        events.publishEvent(new NotificationRequested(evidence.authorId(), received ? "payment_evidence_received" : "payment_evidence_disputed",
            evidence.conversationId(), evidence.dealId(), student));
    }
}
