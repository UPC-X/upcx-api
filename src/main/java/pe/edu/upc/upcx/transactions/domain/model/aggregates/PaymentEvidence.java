package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.EvidenceStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;

/**
 * A receipt a participant attaches while the deal is agreed, with what they declare about the transfer. The other
 * participant answers once whether the money arrived. A receipt is corrected by attaching a new one that replaces
 * it, and the corrected one stays as it was. Only the two participants see it, and it never certifies a payment.
 */
public class PaymentEvidence {
    private final UUID id;
    private final UUID conversationId;
    private final UUID dealId;
    private final UUID authorId;
    private final UUID imageId;
    private final PaymentDetails details;
    private final UUID replacesId;
    private final boolean replaced;
    private EvidenceStatus status;
    private UUID reviewerId;
    private String note;

    public PaymentEvidence(UUID id, UUID conversationId, UUID dealId, UUID authorId, UUID imageId, PaymentDetails details,
                           UUID replacesId, boolean replaced, EvidenceStatus status, UUID reviewerId, String note) {
        this.id = id; this.conversationId = conversationId; this.dealId = dealId; this.authorId = authorId; this.imageId = imageId;
        this.details = details; this.replacesId = replacesId; this.replaced = replaced;
        this.status = status; this.reviewerId = reviewerId; this.note = note;
    }

    public static PaymentEvidence attach(UUID conversationId, UUID dealId, UUID authorId, UUID imageId, PaymentDetails details, UUID replacesId) {
        return new PaymentEvidence(UUID.randomUUID(), conversationId, dealId, authorId, imageId, details, replacesId, false,
            EvidenceStatus.SENT, null, null);
    }

    /** Only the author corrects a receipt, within the same deal, once, and never after it was declared received. */
    public void ensureCorrectableBy(UUID author, UUID deal) {
        if (!authorId.equals(author) || !dealId.equals(deal)) throw DomainException.invalid("evidence.replace_invalid");
        if (replaced) throw DomainException.conflict("evidence.already_replaced");
        if (status == EvidenceStatus.RECEIVED) throw DomainException.conflict("evidence.already_received");
    }

    public void declareReceived(UUID reviewer) {
        ensureReviewableBy(reviewer);
        status = EvidenceStatus.RECEIVED;
        reviewerId = reviewer;
    }

    /** The receiver does not recognise the payment. A blank note counts as none. */
    public void dispute(UUID reviewer, String note) {
        ensureReviewableBy(reviewer);
        status = EvidenceStatus.DISPUTED;
        reviewerId = reviewer;
        this.note = note == null || note.isBlank() ? null : note.strip();
    }

    // The other participant answers once, about the receipt as it was sent; a correction gets its own answer.
    private void ensureReviewableBy(UUID reviewer) {
        if (authorId.equals(reviewer)) throw DomainException.forbidden("evidence.own");
        if (replaced) throw DomainException.conflict("evidence.already_replaced");
        if (status != EvidenceStatus.SENT) throw DomainException.conflict("evidence.already_reviewed");
    }

    public UUID id() { return id; }
    public UUID conversationId() { return conversationId; }
    public UUID dealId() { return dealId; }
    public UUID authorId() { return authorId; }
    public UUID imageId() { return imageId; }
    public PaymentDetails details() { return details; }
    public UUID replacesId() { return replacesId; }
    public EvidenceStatus status() { return status; }
    public UUID reviewerId() { return reviewerId; }
    public String note() { return note; }
}
