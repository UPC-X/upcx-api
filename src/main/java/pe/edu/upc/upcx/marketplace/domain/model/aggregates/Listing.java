package pe.edu.upc.upcx.marketplace.domain.model.aggregates;

import java.util.List;
import java.util.UUID;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingDetails;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingPhotos;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Something a student offers. The seller edits it while nobody holds it. A single item is reserved by the deal both
 * participants accept and sold when that deal is completed; a continuous offer stays available through every deal.
 * Every change happens with the listing row locked, before any deal of it is locked.
 */
public class Listing {
    private final UUID id;
    private final UUID sellerId;
    private ListingDetails details;
    private List<UUID> photos;
    private ListingStatus status;
    private UUID reservedDealId;

    public Listing(UUID id, UUID sellerId, ListingDetails details, List<UUID> photos, ListingStatus status, UUID reservedDealId) {
        this.id = id; this.sellerId = sellerId; this.details = details; this.photos = photos;
        this.status = status; this.reservedDealId = reservedDealId;
    }

    public static Listing publish(UUID sellerId, ListingDetails details, ListingPhotos photos) {
        return new Listing(UUID.randomUUID(), sellerId, details, photos.ids(), ListingStatus.AVAILABLE, null);
    }

    /** Only the seller edits, and never while a deal holds the listing or after it sold. */
    public void ensureEditableBy(UUID student) {
        if (!sellerId.equals(student)) throw DomainException.forbidden("access.not_yours");
        if (status == ListingStatus.RESERVED || status == ListingStatus.SOLD) throw DomainException.conflict("listing.locked");
    }

    public void ensureNotWithdrawn() {
        if (status == ListingStatus.WITHDRAWN) throw DomainException.conflict("listing.withdrawn");
    }

    public void revise(ListingDetails details, ListingPhotos photos) {
        ensureNotWithdrawn();
        this.details = details;
        this.photos = photos.ids();
    }

    /** Withdrawn listings leave every list but keep their conversations and deals. */
    public void withdraw() { status = ListingStatus.WITHDRAWN; }

    /** Sellers switch between available, paused and sold; a continuous offer is never sold. Returns whether anything changed. */
    public boolean changeStatus(ListingStatus target) {
        if (target == status) return false;
        ensureNotWithdrawn();
        if (target == ListingStatus.SOLD && details.continuous()) throw DomainException.conflict("listing.continuous_not_sold");
        var allowed = switch (target) {
            case PAUSED -> status == ListingStatus.AVAILABLE;
            case AVAILABLE -> status == ListingStatus.PAUSED;
            case SOLD -> status == ListingStatus.AVAILABLE || status == ListingStatus.PAUSED;
            default -> false;
        };
        if (!allowed) throw DomainException.conflict("listing.status_change_not_allowed");
        status = target;
        return true;
    }

    /** A conversation opens only on an available listing of someone else. */
    public void ensureOpenTo(UUID buyer) {
        if (sellerId.equals(buyer)) throw DomainException.invalid("listing.own");
        if (status != ListingStatus.AVAILABLE) throw DomainException.conflict("listing.unavailable");
    }

    public boolean isReservedFor(UUID dealId) { return status == ListingStatus.RESERVED && dealId.equals(reservedDealId); }

    /**
     * Both participants accepted the deal. A single item is reserved for it, so competing deals can no longer be
     * accepted; a continuous offer stays available. Returns whether the listing changed.
     */
    public boolean reserveFor(UUID dealId) {
        if (details.continuous()) return false;
        if (status != ListingStatus.AVAILABLE) throw DomainException.conflict("deal.reserved_elsewhere");
        status = ListingStatus.RESERVED;
        reservedDealId = dealId;
        return true;
    }

    /** Gives the listing back when its deal is revised or cancelled. Returns whether this deal held it. */
    public boolean releaseReservationOf(UUID dealId) {
        if (!isReservedFor(dealId)) return false;
        status = ListingStatus.AVAILABLE;
        reservedDealId = null;
        return true;
    }

    /** Whether this deal is the one the listing names as holding it, reserved or already sold through it. */
    public boolean isHeldBy(UUID dealId) { return dealId.equals(reservedDealId); }

    /**
     * Both participants confirmed the delivery. A single item is sold and keeps the deal that sold it; a continuous
     * offer stays available. Returns whether the listing changed.
     */
    public boolean sellThrough(UUID dealId) {
        if (details.continuous()) return false;
        if (!isHeldBy(dealId)) throw DomainException.forbidden("access.not_yours");
        status = ListingStatus.SOLD;
        return true;
    }

    public UUID id() { return id; }
    public UUID sellerId() { return sellerId; }
    public ListingDetails details() { return details; }
    public List<UUID> photos() { return photos; }
    public UUID cover() { return photos.get(0); }
    public ListingStatus status() { return status; }
    public UUID reservedDealId() { return reservedDealId; }
}
