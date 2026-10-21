package pe.edu.upc.upcx.media.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;

/** A normalized PNG in media storage. Its purpose never changes, so a receipt cannot be reused as a listing photo. */
public record Image(UUID id, UUID ownerId, String objectKey, ImagePurpose purpose) {
    public static Image upload(UUID ownerId, ImagePurpose purpose) {
        var id = UUID.randomUUID();
        return new Image(id, ownerId, purpose.value() + "/" + id + ".png", purpose);
    }

    public boolean isListingPhotoOf(UUID student) { return ownerId.equals(student) && purpose == ImagePurpose.LISTING; }
}
