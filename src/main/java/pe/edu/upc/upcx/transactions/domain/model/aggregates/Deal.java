package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import java.time.Instant;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

/**
 * A meeting the buyer and the seller coordinate in their conversation. Both accept the terms to agree it, which
 * reserves the listing; both confirm the delivery to complete it, which sells the listing. Either may cancel it
 * until it is completed.
 */
public class Deal {
    private final UUID id;
    private final UUID conversationId;
    private final UUID proposerId;
    private DealTerms terms;
    private DealStatus status;
    private boolean buyerAccepted;
    private boolean sellerAccepted;
    private boolean buyerConfirmed;
    private boolean sellerConfirmed;

    public Deal(UUID id, UUID conversationId, UUID proposerId, DealTerms terms, DealStatus status,
                boolean buyerAccepted, boolean sellerAccepted, boolean buyerConfirmed, boolean sellerConfirmed) {
        this.id = id; this.conversationId = conversationId; this.proposerId = proposerId; this.terms = terms; this.status = status;
        this.buyerAccepted = buyerAccepted; this.sellerAccepted = sellerAccepted;
        this.buyerConfirmed = buyerConfirmed; this.sellerConfirmed = sellerConfirmed;
    }

    /** Whoever proposes accepts their own terms; the counterpart still has to. */
    public static Deal propose(UUID conversationId, UUID proposer, boolean byBuyer, DealTerms terms) {
        return new Deal(UUID.randomUUID(), conversationId, proposer, terms, DealStatus.PROPOSED, byBuyer, !byBuyer, false, false);
    }

    /** Terms change only while the deal is open and before anyone declares the delivery. */
    public void ensureRevisable() {
        if (!status.isActive()) throw DomainException.conflict("deal.closed");
        if (buyerConfirmed || sellerConfirmed) throw DomainException.conflict("deal.delivery_declared");
    }

    /** New terms are accepted only by whoever wrote them, so the counterpart must accept them again. */
    public void revise(DealTerms terms, boolean byBuyer) {
        ensureRevisable();
        this.terms = terms;
        status = DealStatus.PROPOSED;
        buyerAccepted = byBuyer;
        sellerAccepted = !byBuyer;
        buyerConfirmed = false;
        sellerConfirmed = false;
    }

    public void cancel() {
        if (status == DealStatus.COMPLETED) throw DomainException.conflict("deal.completed");
        status = DealStatus.CANCELLED;
    }

    public void ensureAwaitingAcceptance() {
        if (status != DealStatus.PROPOSED) throw DomainException.conflict("deal.not_awaiting_acceptance");
    }

    /** Records one participant's acceptance. Returns whether both have now accepted, which agrees the deal. */
    public boolean accept(boolean byBuyer, Instant now) {
        ensureAwaitingAcceptance();
        if (terms.meetingAt().toInstant().isBefore(now)) throw DomainException.conflict("deal.meeting_passed");
        if (byBuyer) buyerAccepted = true; else sellerAccepted = true;
        if (!buyerAccepted || !sellerAccepted) return false;
        status = DealStatus.AGREED;
        return true;
    }

    public void ensureAgreed() {
        if (status != DealStatus.AGREED) throw DomainException.conflict("deal.not_agreed");
    }

    /** Records one participant's confirmation of the delivery. Returns whether both have now confirmed, which completes the deal. */
    public boolean confirmDelivery(boolean byBuyer) {
        ensureAgreed();
        if (byBuyer) buyerConfirmed = true; else sellerConfirmed = true;
        if (!buyerConfirmed || !sellerConfirmed) return false;
        status = DealStatus.COMPLETED;
        return true;
    }

    /** Reviews open once both participants confirmed the delivery. */
    public void ensureReviewable() {
        if (status != DealStatus.COMPLETED) throw DomainException.conflict("review.not_completed");
    }

    public boolean isAgreed() { return status == DealStatus.AGREED; }

    public UUID id() { return id; }
    public UUID conversationId() { return conversationId; }
    public UUID proposerId() { return proposerId; }
    public DealTerms terms() { return terms; }
    public DealStatus status() { return status; }
    public boolean buyerAccepted() { return buyerAccepted; }
    public boolean sellerAccepted() { return sellerAccepted; }
    public boolean buyerConfirmed() { return buyerConfirmed; }
    public boolean sellerConfirmed() { return sellerConfirmed; }
}
