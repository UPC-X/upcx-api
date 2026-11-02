package pe.edu.upc.upcx.media.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;
import pe.edu.upc.upcx.media.application.internal.ImageService;

@Component
public class MediaAccountClosure implements AccountClosure {
    private final ImageService images;

    public MediaAccountClosure(ImageService images) { this.images = images; }

    @Override public void close(UUID student) { images.removeListingPhotosOf(student); }
}
