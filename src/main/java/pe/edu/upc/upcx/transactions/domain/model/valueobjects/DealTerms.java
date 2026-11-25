package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * What two students agree on: the price, always, and optionally where and when they meet. Students who settle the
 * handover in their chat close the deal on the price alone; a blank point counts as none.
 */
public record DealTerms(BigDecimal price, String campus, String meetingPoint, OffsetDateTime meetingAt) {
    public DealTerms {
        meetingPoint = meetingPoint == null || meetingPoint.isBlank() ? null : meetingPoint.strip();
    }

    /** Students meet at the listing's campus and, when they set a time, only at one still ahead. */
    public void requireFitFor(String listingCampus, Instant now) {
        if (!campus.equals(listingCampus)) throw DomainException.invalid("deal.campus_mismatch");
        if (meetingAt != null && !meetingAt.toInstant().isAfter(now)) throw DomainException.invalid("deal.meeting_not_future");
    }

    public boolean hasMeetingTime() { return meetingAt != null; }
}
