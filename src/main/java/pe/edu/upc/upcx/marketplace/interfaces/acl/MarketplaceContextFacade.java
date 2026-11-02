package pe.edu.upc.upcx.marketplace.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.marketplace.domain.model.aggregates.Listing;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Conversations open on listings, and deals reserve and sell single items. Every method locks the listing and runs in
 * the caller's transaction, so a deal always locks its listing before the deal itself.
 */
@Service
public class MarketplaceContextFacade {
    private final ListingRepository listings;

    public MarketplaceContextFacade(ListingRepository listings) { this.listings = listings; }

    public ListingAvailability lockForCoordination(UUID listingId) {
        var listing = locked(listingId);
        return new ListingAvailability(listing.id(), listing.details().campus(), listing.status().value(), listing.reservedDealId(),
            listing.details().continuous());
    }

    /** A buyer can open a conversation only on an available listing of someone else. Answers who its seller is. */
    public UUID requireOpenToBuyer(UUID listingId, UUID buyer) {
        var listing = locked(listingId);
        listing.ensureOpenTo(buyer);
        return listing.sellerId();
    }

    /** Support keeps the listing locked until the report and its review marker have both been saved. */
    public void requireReportable(UUID listingId, UUID reporter) {
        var listing = locked(listingId);
        if (listing.sellerId().equals(reporter)) throw DomainException.forbidden("report.own");
        if (listing.status() == ListingStatus.WITHDRAWN) throw DomainException.notFound("resource.not_found");
    }

    public void markUnderReview(UUID listingId) { listings.markUnderReview(listingId); }

    public void reserve(UUID listingId, UUID dealId) {
        var listing = locked(listingId);
        if (listing.reserveFor(dealId)) listings.saveStatus(listing);
    }

    /** Gives the listing back if this deal held it; otherwise leaves it as it is. */
    public void release(UUID listingId, UUID dealId) {
        var listing = locked(listingId);
        if (listing.releaseReservationOf(dealId)) listings.saveStatus(listing);
    }

    public void completeSale(UUID listingId, UUID dealId) {
        var listing = locked(listingId);
        if (listing.sellThrough(dealId)) listings.saveStatus(listing);
    }

    private Listing locked(UUID id) {
        return listings.findForUpdate(id).orElseThrow(() -> DomainException.notFound("resource.not_found"));
    }
}
