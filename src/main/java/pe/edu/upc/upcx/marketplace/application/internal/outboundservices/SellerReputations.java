package pe.edu.upc.upcx.marketplace.application.internal.outboundservices;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** What closed deals say about a seller belongs to the transactions context; the catalog only shows it next to the name. */
public interface SellerReputations {
    /**
     * For each seller with history: {@code seller_rating} (average of the reviews received, two decimals),
     * {@code seller_review_count} and {@code seller_sales_count} (completed deals as seller). Sellers with none are absent.
     */
    Map<UUID, Map<String,Object>> of(Collection<UUID> sellers);
}
