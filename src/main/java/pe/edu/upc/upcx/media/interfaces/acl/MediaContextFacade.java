package pe.edu.upc.upcx.media.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Photos for the marketplace and private receipts for transactions. */
@Service
public class MediaContextFacade {
    private final ImageService images;
    private final ImageRepository repository;

    public MediaContextFacade(ImageService images, ImageRepository repository) { this.images = images; this.repository = repository; }

    /** A listing can only show photos its seller uploaded as listing photos. */
    public void requireListingPhoto(UUID imageId, UUID seller) {
        var image = repository.findById(imageId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        if (!image.isListingPhotoOf(seller)) throw DomainException.forbidden("access.not_yours");
    }

    /** Stores a receipt within the caller's transaction; the object is deleted again if it rolls back. */
    public UUID storePaymentEvidence(UUID author, MultipartFile file) {
        return images.save(author, file, ImagePurpose.PAYMENT_EVIDENCE).id();
    }

    public ImageContent paymentEvidence(UUID imageId) {
        var object = images.content(images.find(imageId, ImagePurpose.PAYMENT_EVIDENCE));
        return new ImageContent(object.stream(), object.length());
    }
}
