package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.events.DealEvent;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealEventType;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.Participant;

/**
 * A sale the buyer and the seller close in their conversation. Both accept the terms to agree it, which reserves a
 * single item; both confirm the delivery to complete it, which sells that item. Either may cancel it until it is
 * completed or, when they set a meeting time, report that the other did not come; the system cancels it when nobody
 * confirms the delivery long after the meeting or, without one, long after they agreed. Every change records the step
 * that caused it, and a closed deal stays in the conversation as history.
 */
public class Deal {
    private final UUID id;
    private final UUID conversationId;
    private final UUID proposerId;
    private DealTerms terms;
    private int revision;
    private DealStatus status;
    private boolean buyerAccepted;
    private boolean sellerAccepted;
    private boolean buyerConfirmed;
    private boolean sellerConfirmed;
    private Instant agreedAt;
    private final List<DealEvent> events = new ArrayList<>();

    public Deal(UUID id, UUID conversationId, UUID proposerId, DealTerms terms, int revision, DealStatus status,
                boolean buyerAccepted, boolean sellerAccepted, boolean buyerConfirmed, boolean sellerConfirmed, Instant agreedAt) {
        this.id = id; this.conversationId = conversationId; this.proposerId = proposerId; this.terms = terms;
        this.revision = revision; this.status = status;
        this.buyerAccepted = buyerAccepted; this.sellerAccepted = sellerAccepted;
        this.buyerConfirmed = buyerConfirmed; this.sellerConfirmed = sellerConfirmed;
        this.agreedAt = agreedAt;
    }

    /** Whoever proposes accepts their own terms; the counterpart still has to. */
    public static Deal propose(UUID conversationId, Participant proposer, DealTerms terms) {
        var deal = new Deal(UUID.randomUUID(), conversationId, proposer.id(), terms, 1, DealStatus.PROPOSED,
            proposer.buyer(), !proposer.buyer(), false, false, null);
        deal.record(proposer, DealEventType.PROPOSED, null);
        return deal;
    }

    /** Terms change only while the deal is open and before anyone declares the delivery. */
    public void ensureRevisable() {
        ensureOpen();
        if (buyerConfirmed || sellerConfirmed) throw DomainException.conflict("deal.delivery_declared");
    }

    /** New terms are accepted only by whoever wrote them, so the counterpart must accept them again. */
    public void revise(DealTerms terms, Participant by) {
        ensureRevisable();
        this.terms = terms;
        revision++;
        status = DealStatus.PROPOSED;
        agreedAt = null;
        buyerAccepted = by.buyer();
        sellerAccepted = !by.buyer();
        record(by, DealEventType.REVISED, null);
    }

    /** Cancelling again changes nothing. A blank reason counts as none. Returns whether this call cancelled the deal. */
    public boolean cancel(Participant by, String reason) {
        if (status == DealStatus.CANCELLED) return false;
        ensureOpen();
        status = DealStatus.CANCELLED;
        record(by, DealEventType.CANCELLED, reason == null || reason.isBlank() ? null : reason.strip());
        return true;
    }

    public void ensureAwaitingAcceptance() {
        ensureOpen();
        if (status != DealStatus.PROPOSED) throw DomainException.conflict("deal.not_awaiting_acceptance");
    }

    /** A participant accepts the terms their screen shows: if the deal was revised since, they must read the new terms first. */
    public void ensureRevision(Integer shown) {
        if (shown != null && shown != revision) throw DomainException.conflict("deal.terms_changed");
    }

    /** Records one participant's acceptance. Returns whether both have now accepted, which agrees the deal. */
    public boolean accept(Participant by, Instant now) {
        ensureAwaitingAcceptance();
        if (terms.hasMeetingTime() && terms.meetingAt().toInstant().isBefore(now)) throw DomainException.conflict("deal.meeting_passed");
        if (by.buyer() ? buyerAccepted : sellerAccepted) return false;
        if (by.buyer()) buyerAccepted = true; else sellerAccepted = true;
        record(by, DealEventType.ACCEPTED, null);
        if (!buyerAccepted || !sellerAccepted) return false;
        status = DealStatus.AGREED;
        agreedAt = now;
        return true;
    }

    public void ensureAgreed() {
        ensureOpen();
        if (status != DealStatus.AGREED) throw DomainException.conflict("deal.not_agreed");
    }

    /** Records one participant's confirmation of the delivery. Returns whether both have now confirmed, which completes the deal. */
    public boolean confirmDelivery(Participant by) {
        ensureAgreed();
        if (by.buyer() ? buyerConfirmed : sellerConfirmed) return false;
        if (by.buyer()) buyerConfirmed = true; else sellerConfirmed = true;
        record(by, DealEventType.CONFIRMED, null);
        if (!buyerConfirmed || !sellerConfirmed) return false;
        status = DealStatus.COMPLETED;
        return true;
    }

    /**
     * A participant who waited at the meeting point declares that the other did not come. The declaration closes the
     * deal once the waiting time after the meeting is over, and never after someone declared the delivery. Without a
     * meeting time nobody can tell who failed to come, so such a deal is only cancelled.
     */
    public void reportNoShow(Participant by, Instant now, Duration waitingTime) {
        ensureAgreed();
        if (buyerConfirmed || sellerConfirmed) throw DomainException.conflict("deal.no_show_after_delivery");
        if (!terms.hasMeetingTime()) throw DomainException.conflict("deal.no_show_without_time");
        if (now.isBefore(terms.meetingAt().toInstant().plus(waitingTime))) throw DomainException.conflict("deal.no_show_too_early");
        status = DealStatus.NO_SHOW;
        record(by, DealEventType.NO_SHOW_REPORTED, null);
    }

    /**
     * An agreed deal that nobody confirmed once the grace time after the meeting (or, without one, after the agreement)
     * is over is cancelled by the system, so its reservation does not hold the listing forever. A single confirmation
     * keeps it open: the other participant can still confirm or cancel. Returns whether this call cancelled the deal.
     */
    public boolean expire(Instant now, Duration graceTime) {
        if (status != DealStatus.AGREED || buyerConfirmed || sellerConfirmed) return false;
        var since = terms.hasMeetingTime() ? terms.meetingAt().toInstant() : agreedAt;
        if (since == null || !now.isAfter(since.plus(graceTime))) return false;
        status = DealStatus.CANCELLED;
        events.add(DealEvent.of(id, null, DealEventType.EXPIRED, null));
        return true;
    }

    /** Reviews open once both participants confirmed the delivery. */
    public void ensureReviewable() {
        if (status != DealStatus.COMPLETED) throw DomainException.conflict("review.not_completed");
    }

    public boolean isAgreed() { return status == DealStatus.AGREED; }

    /** The steps taken since the deal was loaded, oldest first. Taking them clears them, so each is stored once. */
    public List<DealEvent> takeEvents() {
        var taken = List.copyOf(events);
        events.clear();
        return taken;
    }

    // Completed, cancelled and no-show deals are history: nobody acts on them anymore.
    private void ensureOpen() {
        if (status == DealStatus.COMPLETED) throw DomainException.conflict("deal.completed");
        if (!status.isActive()) throw DomainException.conflict("deal.closed");
    }

    private void record(Participant by, DealEventType type, String reason) {
        events.add(DealEvent.of(id, by.id(), type, reason));
    }

    public UUID id() { return id; }
    public UUID conversationId() { return conversationId; }
    public UUID proposerId() { return proposerId; }
    public DealTerms terms() { return terms; }
    public int revision() { return revision; }
    public DealStatus status() { return status; }
    public boolean buyerAccepted() { return buyerAccepted; }
    public boolean sellerAccepted() { return sellerAccepted; }
    public boolean buyerConfirmed() { return buyerConfirmed; }
    public boolean sellerConfirmed() { return sellerConfirmed; }
    public Instant agreedAt() { return agreedAt; }
}
