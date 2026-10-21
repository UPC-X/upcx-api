package pe.edu.upc.upcx.transactions.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.marketplace.application.internal.outboundservices.ListingCoordinations;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;

/** Answers the marketplace's question about open deals without the marketplace depending on transactions. */
@Component
public class ListingCoordinationsAdapter implements ListingCoordinations {
    private final DealRepository deals;

    public ListingCoordinationsAdapter(DealRepository deals) { this.deals = deals; }

    @Override public boolean hasActiveFor(UUID listingId) { return deals.countActiveForListing(listingId) > 0; }
}
