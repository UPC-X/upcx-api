package pe.edu.upc.upcx.marketplace.domain.model.commands;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingDetails;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingPhotos;

/** A listing as the seller submits it, to publish or to edit. The description is checked before the photos. */
public record SaveListingCommand(String title, String description, BigDecimal price, String campus, String category,
                                 String condition, UUID imageId, List<UUID> imageIds, String type, Boolean continuous) {
    public ListingDetails details() {
        return ListingDetails.of(title, description, price, campus, category, condition, type, Boolean.TRUE.equals(continuous));
    }

    public ListingPhotos photos() { return ListingPhotos.of(imageId, imageIds); }
}
