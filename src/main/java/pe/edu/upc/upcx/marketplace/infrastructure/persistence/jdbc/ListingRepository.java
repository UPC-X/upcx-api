package pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.marketplace.domain.model.aggregates.Listing;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingDetails;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;

/** Listings as aggregates. Photos are stored in order; position 0 is the cover, mirrored in {@code listings.image_id}. */
@Repository
public class ListingRepository {
    private final JdbcClient db;

    public ListingRepository(JdbcClient db) { this.db = db; }

    /** Every change to a listing starts by locking it, before any deal of it is locked. */
    public Optional<Listing> findForUpdate(UUID id) {
        var found = db.sql("SELECT * FROM listings WHERE id=? FOR UPDATE").param(id).query().listOfRows().stream().findFirst();
        if (found.isEmpty()) return Optional.empty();
        var row = found.get();
        var photos = db.sql("SELECT image_id FROM listing_images WHERE listing_id=? ORDER BY position").param(id).query(UUID.class).list();
        var details = new ListingDetails((String) row.get("title"), (String) row.get("description"), (BigDecimal) row.get("price"),
            (String) row.get("campus"), (String) row.get("category"), (String) row.get("condition"), (String) row.get("type"),
            (Boolean) row.get("continuous"));
        return Optional.of(new Listing(id, (UUID) row.get("seller_id"), details, photos.isEmpty() ? List.of((UUID) row.get("image_id")) : photos,
            ListingStatus.of((String) row.get("status")), (UUID) row.get("reserved_deal_id")));
    }

    public void insert(Listing listing) {
        var d = listing.details();
        db.sql("INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id,type,continuous) VALUES (?,?,?,?,?,?,?,?,?,?,?)")
            .params(listing.id(), listing.sellerId(), d.title(), d.description(), d.price(), d.campus(), d.category(), d.condition(),
                listing.cover(), d.type(), d.continuous()).update();
        savePhotos(listing);
    }

    public void update(Listing listing) {
        var d = listing.details();
        db.sql("UPDATE listings SET title=?,description=?,price=?,campus=?,category=?,condition=?,image_id=?,type=?,continuous=? WHERE id=?")
            .params(d.title(), d.description(), d.price(), d.campus(), d.category(), d.condition(), listing.cover(), d.type(), d.continuous(),
                listing.id()).update();
        db.sql("DELETE FROM listing_images WHERE listing_id=?").param(listing.id()).update();
        savePhotos(listing);
    }

    public void saveStatus(Listing listing) {
        db.sql("UPDATE listings SET status=?,reserved_deal_id=? WHERE id=?")
            .params(listing.status().value(), listing.reservedDealId(), listing.id()).update();
    }

    /**
     * Locks in a stable order first, so a deal step on any of them waits and then finds it withdrawn. A sold listing
     * stays sold: it is also the buyer's record.
     */
    public void withdrawAllOf(UUID seller) {
        db.sql("SELECT id FROM listings WHERE seller_id=? ORDER BY id FOR UPDATE").param(seller).query(UUID.class).list();
        db.sql("UPDATE listings SET status='withdrawn',reserved_deal_id=NULL WHERE seller_id=? AND status NOT IN ('sold','withdrawn')").param(seller).update();
    }

    public void markUnderReview(UUID id) { db.sql("UPDATE listings SET under_review=true WHERE id=?").param(id).update(); }

    private void savePhotos(Listing listing) {
        for (int position = 0; position < listing.photos().size(); position++) {
            db.sql("INSERT INTO listing_images(listing_id,image_id,position) VALUES (?,?,?)")
                .params(listing.id(), listing.photos().get(position), position).update();
        }
    }
}
