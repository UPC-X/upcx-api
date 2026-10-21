package pe.edu.upc.upcx.marketplace.interfaces.acl;

import java.util.UUID;

/** What a deal needs to know about its listing, read while the listing is locked. */
public record ListingAvailability(UUID id, String campus, String status, UUID reservedDealId, boolean continuous) {
    public boolean isAvailable() { return "available".equals(status); }

    /** Whether this deal currently holds the reservation. */
    public boolean isReservedFor(UUID dealId) { return "reserved".equals(status) && dealId.equals(reservedDealId); }

    /** Whether an agreed deal can go on to its delivery: a continuous offer serves every deal, a single item only the one holding it. */
    public boolean isCommittedTo(UUID dealId) { return continuous || dealId.equals(reservedDealId); }
}
