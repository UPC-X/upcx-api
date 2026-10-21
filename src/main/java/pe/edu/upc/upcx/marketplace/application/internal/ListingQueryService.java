package pe.edu.upc.upcx.marketplace.application.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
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

@Service
public class ListingQueryService {
    // Quick picks only: they are not official meeting points.
    private static final List<String> SUGGESTED_MEETING_POINTS = List.of("Entrada principal", "Biblioteca", "Cafetería");
    private final ListingQueryRepository listings;

    public ListingQueryService(ListingQueryRepository listings) { this.listings = listings; }

    public CatalogPage search(SearchListingsQuery query) { return listings.search(query); }
    public CatalogPage search(UUID viewer, SearchListingsQuery query, UUID sellerId) { return listings.search(viewer, query, sellerId); }

    public Map<String,Object> listing(UUID viewer, UUID id) { return listings.visibleTo(viewer, id); }

    public Map<String,Object> published(UUID id) { return listings.stored(id); }

    public List<Map<String,Object>> ownListings(UUID seller, Pagination page) { return listings.bySeller(seller, page); }
    public CatalogPage ownPage(UUID seller, String status, Pagination page) {
        if (!status.isEmpty() && java.util.Arrays.stream(ListingStatus.values()).noneMatch(item -> item.value().equals(status))) {
            throw DomainException.invalid("listing.status_invalid");
        }
        return listings.bySellerPage(seller, status, page);
    }

    public List<Map<String,Object>> favorites(UUID student, Pagination page) { return listings.favoritesOf(student, page); }
    public CatalogPage favoritesPage(UUID student, Pagination page) { return listings.favoritesPage(student, page); }

    /** The values the catalog accepts, so clients build their forms and filters from the server. */
    public Map<String,Object> meta() {
        var points = new LinkedHashMap<String,Object>();
        for (var campus : Campus.all()) points.put(campus, SUGGESTED_MEETING_POINTS);
        var meta = new LinkedHashMap<String,Object>();
        meta.put("campuses", Campus.all()); meta.put("categories", Category.all()); meta.put("conditions", ListingCondition.all());
        meta.put("types", ListingType.all()); meta.put("suggested_meeting_points", points);
        return meta;
    }
}
