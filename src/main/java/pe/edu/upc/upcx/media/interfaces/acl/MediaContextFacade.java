package pe.edu.upc.upcx.media.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.domain.model.aggregates.Image;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Photos for the marketplace, private receipts for transactions and private photos for conversations. */
@Service
public class MediaContextFacade {
    private final ImageService images;
    private final ImageRepository repository;

    public MediaContextFacade(ImageService images, ImageRepository repository) { this.images = images; this.repository = repository; }

    /** A listing can only show photos its seller uploaded as listing photos. */
    public void requireListingPhoto(UUID imageId, UUID seller) {
        var image = repository.findForUpdate(imageId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        if (!image.isListingPhotoOf(seller)) throw DomainException.forbidden("access.not_yours");
    }

    /** Stores a receipt within the caller's transaction; the object is deleted again if it rolls back. */
    public UUID storePaymentEvidence(UUID author, MultipartFile file) {
        return images.save(author, file, ImagePurpose.PAYMENT_EVIDENCE).id();
    }

    /** A chat photo is stored before the message's transaction, scaled to what a phone screen shows. */
    public PreparedImage prepareChatPhoto(UUID author, MultipartFile file) {
        return new PreparedImage(images.prepareScaled(author, file, ImagePurpose.CHAT_PHOTO, 1600));
    }

    public UUID attach(PreparedImage prepared) { return images.attach(prepared.image).id(); }

    public ImageContent chatPhoto(UUID imageId) {
        var object = images.content(images.find(imageId, ImagePurpose.CHAT_PHOTO));
        return new ImageContent(object.stream(), object.length(), object.contentType());
    }

    public PreparedImage preparePaymentEvidence(UUID author, MultipartFile file) {
        return new PreparedImage(images.prepare(author, file, null, ImagePurpose.PAYMENT_EVIDENCE));
    }

    public UUID attachPaymentEvidence(PreparedImage prepared) { return images.attach(prepared.image).id(); }
    public void discard(PreparedImage prepared) { images.discard(prepared.image); }
    public static final class PreparedImage {
        private final Image image;
        private PreparedImage(Image image) { this.image = image; }
    }

    public ImageContent paymentEvidence(UUID imageId) {
        var object = images.content(images.find(imageId, ImagePurpose.PAYMENT_EVIDENCE));
        return new ImageContent(object.stream(), object.length(), object.contentType());
    }
}
