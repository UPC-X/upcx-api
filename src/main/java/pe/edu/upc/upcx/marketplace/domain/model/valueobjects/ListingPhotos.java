package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import java.util.List;
import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** One to five distinct photos in display order. The first is the cover. */
public record ListingPhotos(List<UUID> ids) {
    public static final int MAX = 5;

    public ListingPhotos {
        if (ids.isEmpty() || ids.size() > MAX || ids.stream().distinct().count() != ids.size()) throw DomainException.invalid("listing.photos_invalid");
        ids = List.copyOf(ids);
    }

    // imageId is the single-photo form kept for older clients; when both are sent, imageId must be the cover.
    public static ListingPhotos of(UUID imageId, List<UUID> imageIds) {
        var ids = imageIds == null || imageIds.isEmpty() ? (imageId == null ? List.<UUID>of() : List.of(imageId)) : imageIds;
        var photos = new ListingPhotos(ids);
        if (imageId != null && !imageId.equals(ids.get(0))) throw DomainException.invalid("listing.cover_not_first");
        return photos;
    }

    public UUID cover() { return ids.get(0); }
}
