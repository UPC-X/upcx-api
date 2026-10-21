package pe.edu.upc.upcx.marketplace.application.internal.outboundservices;

import java.util.UUID;

/** Deals live in the transactions context; a seller cannot edit a listing while one of them is still open. */
public interface ListingCoordinations {
    /** Whether a deal of the listing is proposed or agreed. */
    boolean hasActiveFor(UUID listingId);
}
