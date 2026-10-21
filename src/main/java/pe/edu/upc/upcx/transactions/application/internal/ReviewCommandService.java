package pe.edu.upc.upcx.transactions.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Review;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.ReviewRepository;

@Service
public class ReviewCommandService {
    private final CommunicationContextFacade communication;
    private final DealRepository deals;
    private final ReviewRepository reviews;

    public ReviewCommandService(CommunicationContextFacade communication, DealRepository deals, ReviewRepository reviews) {
        this.communication = communication; this.deals = deals; this.reviews = reviews;
    }

    /** Each completed deal of the conversation is reviewed on its own, also after a later deal started. */
    @Transactional
    public void review(UUID student, UUID conversationId, UUID dealId, int rating, String comment) {
        communication.participants(student, conversationId);
        var deal = deals.findNamedForUpdate(conversationId, dealId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        deal.ensureReviewable();
        if (reviews.exists(deal.id(), student)) throw DomainException.conflict("review.duplicate");
        reviews.insert(Review.write(deal.id(), student, rating, comment));
        communication.recordActivity(conversationId);
    }
}
