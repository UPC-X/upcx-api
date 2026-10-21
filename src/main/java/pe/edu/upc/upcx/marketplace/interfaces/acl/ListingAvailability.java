package pe.edu.upc.upcx.marketplace.interfaces.acl;

import java.util.UUID;

/** What a deal needs to know about its listing, read while the listing is locked. */
public record ListingAvailability(UUID id, String campus, String status, UUID reservedDealId) {
    public boolean isAvailable() { return "available".equals(status); }

    /** Whether this deal currently holds the reservation. */
    public boolean isReservedFor(UUID dealId) { return "reserved".equals(status) && dealId.equals(reservedDealId); }

    /** Whether the listing names this deal as the one holding it, reserved or already sold through it. */
    public boolean isHeldBy(UUID dealId) { return dealId.equals(reservedDealId); }
}
