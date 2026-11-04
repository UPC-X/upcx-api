package pe.edu.upc.upcx.marketplace.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.FavoriteRepository;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingRepository;

/** What a closed account still offered leaves the catalog, and the favorites around the account's listings go with it. */
@Component
public class ListingAccountClosure implements AccountClosure {
    private final ListingRepository listings;
    private final FavoriteRepository favorites;

    public ListingAccountClosure(ListingRepository listings, FavoriteRepository favorites) { this.listings = listings; this.favorites = favorites; }

    @Override public void close(UUID student) {
        listings.withdrawAllOf(student);
        favorites.removeAllAround(student);
    }
}
