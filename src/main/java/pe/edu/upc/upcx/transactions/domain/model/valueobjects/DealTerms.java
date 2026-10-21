package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** What two students agree on: the price, and where and when they meet. */
public record DealTerms(BigDecimal price, String campus, String meetingPoint, OffsetDateTime meetingAt) {
    public DealTerms {
        meetingPoint = meetingPoint.strip();
    }

    /** Students meet at the listing's campus, and only at a time still ahead. */
    public void requireFitFor(String listingCampus, Instant now) {
        if (!campus.equals(listingCampus)) throw DomainException.invalid("deal.campus_mismatch");
        if (!meetingAt.toInstant().isAfter(now)) throw DomainException.invalid("deal.meeting_not_future");
    }
}
