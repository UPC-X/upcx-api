package pe.edu.upc.upcx.marketplace.application.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.marketplace.application.internal.outboundservices.SellerReputations;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.Category;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingCondition;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingType;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingQueryRepository;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingQueryRepository.CatalogPage;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Campus;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;

@Service
public class ListingQueryService {
    // Quick picks only: they are not official meeting points.
    private static final List<String> SUGGESTED_MEETING_POINTS = List.of("Entrada principal", "Biblioteca", "Cafetería");
    private static final Map<String, String> LABEL_KEYS = Map.ofEntries(
        Map.entry("Monterrico", "meta.campus.monterrico"),
        Map.entry("San Miguel", "meta.campus.san_miguel"),
        Map.entry("San Isidro", "meta.campus.san_isidro"),
        Map.entry("Villa", "meta.campus.villa"),
        Map.entry("Tecnología", "meta.category.tecnologia"),
        Map.entry("Libros", "meta.category.libros"),
        Map.entry("Ropa", "meta.category.ropa"),
        Map.entry("Otros", "meta.category.otros"),
        Map.entry("Nuevo", "meta.condition.nuevo"),
        Map.entry("Como nuevo", "meta.condition.como_nuevo"),
        Map.entry("Usado", "meta.condition.usado"),
        Map.entry("product", "meta.type.product"),
        Map.entry("service", "meta.type.service"),
        Map.entry("tutoring", "meta.type.tutoring"),
        Map.entry("Entrada principal", "meta.point.entrance"),
        Map.entry("Biblioteca", "meta.point.library"),
        Map.entry("Cafetería", "meta.point.cafeteria"));
    private final ListingQueryRepository listings;
    private final Messages messages;
    private final SellerReputations reputations;

    @Autowired
    public ListingQueryService(ListingQueryRepository listings, Messages messages, SellerReputations reputations) {
        this.listings = listings;
        this.messages = messages;
        this.reputations = reputations;
    }

    public ListingQueryService(ListingQueryRepository listings, Messages messages) { this(listings, messages, null); }

    public CatalogPage search(SearchListingsQuery query) { return withReputation(listings.search(query)); }
    public CatalogPage search(UUID viewer, SearchListingsQuery query, UUID sellerId) { return withReputation(listings.search(viewer, query, sellerId)); }

    public Map<String,Object> listing(UUID viewer, UUID id) { return withReputation(List.of(listings.visibleTo(viewer, id))).get(0); }

    private CatalogPage withReputation(CatalogPage page) { withReputation(page.items()); return page; }

    /** Every listing a buyer browses says how its seller has done: rating, reviews and sales, zero when there are none yet. */
    private List<Map<String,Object>> withReputation(List<Map<String,Object>> items) {
        if (reputations == null || items.isEmpty()) return items;
        var bySeller = reputations.of(items.stream().map(item -> (UUID) item.get("seller_id")).toList());
        for (var item : items) {
            var reputation = bySeller.getOrDefault(item.get("seller_id"), Map.of());
            item.put("seller_rating", reputation.getOrDefault("seller_rating", 0));
            item.put("seller_review_count", reputation.getOrDefault("seller_review_count", 0L));
            item.put("seller_sales_count", reputation.getOrDefault("seller_sales_count", 0L));
        }
        return items;
    }

    public Map<String,Object> published(UUID id) { return listings.stored(id); }

    public List<Map<String,Object>> ownListings(UUID seller, Pagination page) { return listings.bySeller(seller, page); }
    public CatalogPage ownPage(UUID seller, String status, Pagination page) {
        if (!status.isEmpty() && java.util.Arrays.stream(ListingStatus.values()).noneMatch(item -> item.value().equals(status))) {
            throw DomainException.invalid("listing.status_invalid");
        }
        return listings.bySellerPage(seller, status, page);
    }

    public List<Map<String,Object>> favorites(UUID student, Pagination page) { return withReputation(listings.favoritesOf(student, page)); }
    public CatalogPage favoritesPage(UUID student, Pagination page) { return withReputation(listings.favoritesPage(student, page)); }

    /** The values the catalog accepts, so clients build their forms and filters from the server. */
    public Map<String,Object> meta() {
        var points = new LinkedHashMap<String,Object>();
        for (var campus : Campus.all()) points.put(campus, SUGGESTED_MEETING_POINTS);
        var meta = new LinkedHashMap<String,Object>();
        meta.put("campuses", Campus.all()); meta.put("categories", Category.all()); meta.put("conditions", ListingCondition.all());
        meta.put("types", ListingType.all()); meta.put("suggested_meeting_points", points);
        var pointOptions = new LinkedHashMap<String,Object>();
        for (var campus : Campus.all()) pointOptions.put(campus, options(SUGGESTED_MEETING_POINTS));
        meta.put("suggested_meeting_point_options", pointOptions);
        meta.put("campus_options", options(Campus.all()));
        meta.put("category_options", options(Category.all()));
        meta.put("condition_options", options(ListingCondition.all()));
        meta.put("type_options", options(ListingType.all()));
        return meta;
    }

    /** Stored values stay unchanged. Labels follow the request language. */
    private List<Map<String,String>> options(List<String> values) {
        return values.stream().map(value -> Map.of("value", value, "label", messages.get(LABEL_KEYS.get(value)))).toList();
    }
}
