package pe.edu.upc.upcx.media.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;

/** Sanitized bytes in media storage. A receipt can never be reused as a public listing photo. */
public record Image(UUID id, UUID ownerId, String objectKey, ImagePurpose purpose, String contentType) {
    public Image(UUID id, UUID ownerId, String objectKey, ImagePurpose purpose) {
        this(id, ownerId, objectKey, purpose, "image/png");
    }
    public static Image upload(UUID ownerId, ImagePurpose purpose) {
        return upload(ownerId, purpose, "image/png");
    }
    public static Image upload(UUID ownerId, ImagePurpose purpose, String contentType) {
        var id = UUID.randomUUID();
        var key = purpose == ImagePurpose.LISTING ? listingKey(id, false)
            : purpose.value() + "/" + id + ("image/jpeg".equals(contentType) ? ".jpg" : ".png");
        return new Image(id, ownerId, key, purpose, contentType);
    }

    public static String listingKey(UUID id, boolean thumbnail) { return "listing/" + id + (thumbnail ? "/thumb" : "/full"); }

    public boolean hasVariants() { return purpose == ImagePurpose.LISTING && objectKey.equals(listingKey(id, false)); }
    public String thumbnailKey() { return hasVariants() ? listingKey(id, true) : objectKey; }

    public boolean isListingPhotoOf(UUID student) { return ownerId.equals(student) && purpose == ImagePurpose.LISTING; }
}
