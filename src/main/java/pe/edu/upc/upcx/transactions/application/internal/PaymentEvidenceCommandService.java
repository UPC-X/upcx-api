package pe.edu.upc.upcx.transactions.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.PaymentEvidence;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.PaymentEvidenceRepository;

@Service
public class PaymentEvidenceCommandService {
    private final CommunicationContextFacade communication;
    private final MarketplaceContextFacade marketplace;
    private final MediaContextFacade media;
    private final DealRepository deals;
    private final PaymentEvidenceRepository evidences;

    public PaymentEvidenceCommandService(CommunicationContextFacade communication, MarketplaceContextFacade marketplace, MediaContextFacade media,
                                         DealRepository deals, PaymentEvidenceRepository evidences) {
        this.communication = communication; this.marketplace = marketplace; this.media = media; this.deals = deals; this.evidences = evidences;
    }

    @Transactional
    public UUID upload(UUID student, UUID conversationId, MultipartFile file) {
        var conversation = communication.participants(student, conversationId);
        // Match the deal transitions' lock order so cancellation and upload cannot race.
        var listing = marketplace.lockForCoordination(conversation.listingId());
        var deal = deals.findByConversationForUpdate(conversationId).orElseThrow(() -> DomainException.conflict("evidence.no_deal"));
        if (!deal.isAgreed()) throw DomainException.conflict("evidence.deal_not_agreed");
        if (!listing.isHeldBy(deal.id())) throw DomainException.conflict("evidence.reservation_lost");
        var evidence = PaymentEvidence.attach(conversationId, deal.id(), student, media.storePaymentEvidence(student, file));
        evidences.insert(evidence);
        communication.recordActivity(conversationId);
        return evidence.id();
    }
}
