package pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;

/** Listings as the API shows them: stored rows plus the seller's name and the ordered photo ids. */
@Repository
public class ListingQueryRepository {
    // Shared by the page query and its count, so X-Total-Count always matches the filters.
    private static final String ACTIVE_LISTINGS = " FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.status IN ('available','reserved')"
        + " AND (l.title ILIKE ? OR l.description ILIKE ?) AND (? = '' OR l.campus = ?) AND (? = '' OR l.category = ?)"
        + " AND (? = '' OR l.condition = ?) AND (? = '' OR l.type = ?)"
        + " AND (CAST(? AS numeric) IS NULL OR l.price >= CAST(? AS numeric)) AND (CAST(? AS numeric) IS NULL OR l.price <= CAST(? AS numeric))";
    // A block in either direction keeps the seller out of the viewer's catalog.
    private static final String WITHOUT_BLOCKS = " AND (CAST(? AS uuid) IS NULL OR NOT EXISTS (SELECT 1 FROM student_blocks x"
        + " WHERE (x.blocker_id=? AND x.blocked_id=l.seller_id) OR (x.blocker_id=l.seller_id AND x.blocked_id=?)))";
    private final JdbcClient db;

    public record CatalogPage(List<Map<String,Object>> items, long total) {}

    public ListingQueryRepository(JdbcClient db) { this.db = db; }

    public CatalogPage search(SearchListingsQuery query) {
        return search(null, query, null);
    }

    public CatalogPage search(UUID viewer, SearchListingsQuery query, UUID sellerId) {
        var term = "%" + query.text() + "%";
        var filters = Arrays.asList(term, term, query.campus(), query.campus(), query.category(), query.category(),
            query.condition(), query.condition(), query.type(), query.type(), query.minPrice(), query.minPrice(), query.maxPrice(), query.maxPrice(), sellerId, sellerId,
            viewer, viewer, viewer);
        var from = ACTIVE_LISTINGS + " AND (CAST(? AS uuid) IS NULL OR l.seller_id=?)" + WITHOUT_BLOCKS;
        var total = db.sql("SELECT count(*)" + from).params(filters.toArray()).query(Long.class).single();
        var pageArgs = new ArrayList<Object>(filters); pageArgs.add(query.page().limit()); pageArgs.add(query.page().offset());
        pageArgs.add(0, viewer);
        var items = db.sql("SELECT l.*,s.name AS seller_name,EXISTS (SELECT 1 FROM favorites f WHERE f.listing_id=l.id AND f.student_id=?) AS is_favorite"
            + from + " ORDER BY " + query.orderBy() + " LIMIT ? OFFSET ?")
            .params(pageArgs.toArray()).query().listOfRows();
        return new CatalogPage(withPhotos(reviewFlags(items, viewer)), total);
    }

    /** Withdrawn listings are visible only to their seller. */
    public Map<String,Object> visibleTo(UUID viewer, UUID id) {
        var listing = JdbcRows.single(db, "SELECT l.*,s.name AS seller_name,EXISTS (SELECT 1 FROM favorites f WHERE f.listing_id=l.id AND f.student_id=?) AS is_favorite"
            + " FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.id=? AND (l.status <> 'withdrawn' OR l.seller_id=?)", viewer, id, viewer);
        reviewFlags(List.of(listing), viewer);
        return withPhotos(listing);
    }

    /** The stored listing, as a publication returns it. */
    public Map<String,Object> stored(UUID id) { return withPhotos(JdbcRows.single(db, "SELECT l.*,false AS is_favorite FROM listings l WHERE id=?", id)); }

    public List<Map<String,Object>> bySeller(UUID seller, Pagination page) {
        return bySellerPage(seller, "", page).items();
    }

    public CatalogPage bySellerPage(UUID seller, String status, Pagination page) {
        var from = " FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.seller_id=? AND (?='' OR l.status=?)";
        var total = db.sql("SELECT count(*)" + from).params(seller, status, status).query(Long.class).single();
        var items = db.sql("SELECT l.*,s.name AS seller_name,EXISTS (SELECT 1 FROM favorites f WHERE f.listing_id=l.id AND f.student_id=?) AS is_favorite"
            + from + " ORDER BY l.created_at DESC,l.id DESC LIMIT ? OFFSET ?")
            .params(seller, seller, status, status, page.limit(), page.offset()).query().listOfRows();
        return new CatalogPage(withPhotos(items), total);
    }

    public List<Map<String,Object>> favoritesOf(UUID student, Pagination page) {
        return withPhotos(reviewFlags(db.sql("SELECT l.*,s.name AS seller_name,f.created_at AS favorited_at,true AS is_favorite FROM favorites f JOIN listings l ON l.id=f.listing_id JOIN students s ON s.id=l.seller_id WHERE f.student_id=? AND l.status <> 'withdrawn' ORDER BY f.created_at DESC,l.id DESC LIMIT ? OFFSET ?")
            .params(student, page.limit(), page.offset()).query().listOfRows(), student));
    }

    public CatalogPage favoritesPage(UUID student, Pagination page) {
        var total = db.sql("SELECT count(*) FROM favorites f JOIN listings l ON l.id=f.listing_id WHERE f.student_id=? AND l.status<>'withdrawn'")
            .param(student).query(Long.class).single();
        return new CatalogPage(favoritesOf(student, page), total);
    }

    /** Review status is private to the listing owner in every catalog, detail and favorites response. */
    private List<Map<String,Object>> reviewFlags(List<Map<String,Object>> listings, UUID viewer) {
        for (var listing : listings) if (!listing.get("seller_id").equals(viewer)) listing.remove("under_review");
        return listings;
    }

    // Photos are attached in one query per response, so lists stay flat instead of issuing one query per listing.
    private List<Map<String,Object>> withPhotos(List<Map<String,Object>> listings) {
        if (listings.isEmpty()) return listings;
        var ids = listings.stream().map(listing -> listing.get("id")).toList();
        var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var photos = db.sql("SELECT listing_id,image_id FROM listing_images WHERE listing_id IN (" + placeholders + ") ORDER BY listing_id,position")
            .params(ids.toArray()).query().listOfRows();
        var byListing = new HashMap<Object,List<Object>>();
        for (var photo : photos) byListing.computeIfAbsent(photo.get("listing_id"), key -> new ArrayList<>()).add(photo.get("image_id"));
        for (var listing : listings) listing.put("image_ids", byListing.getOrDefault(listing.get("id"), List.of(listing.get("image_id"))));
        return listings;
    }

    private Map<String,Object> withPhotos(Map<String,Object> listing) {
        withPhotos(new ArrayList<>(List.of(listing)));
        return listing;
    }
}
