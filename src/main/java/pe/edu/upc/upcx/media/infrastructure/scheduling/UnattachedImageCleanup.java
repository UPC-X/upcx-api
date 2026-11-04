package pe.edu.upc.upcx.media.infrastructure.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.MaintenanceTask;

/** Picking photos can precede publishing; abandoned uploads expire after a day, in bounded batches. */
@Component
public class UnattachedImageCleanup implements MaintenanceTask {
    private static final Logger log = LoggerFactory.getLogger(UnattachedImageCleanup.class);
    private final ImageRepository images;
    private final ImageService service;
    public UnattachedImageCleanup(ImageRepository images, ImageService service) { this.images = images; this.service = service; }

    @Override public void run() {
        for (var id : images.orphanCandidates()) {
            // One photo that storage refuses must not hold back the batch; its row stays, so the next run retries it.
            try { service.deleteOrphan(id); }
            catch (RuntimeException e) { log.warn("No se pudo retirar la foto sin aviso {}; se reintentará.", id); }
        }
    }
}
