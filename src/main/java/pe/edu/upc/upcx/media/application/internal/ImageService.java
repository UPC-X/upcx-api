package pe.edu.upc.upcx.media.application.internal;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.media.domain.model.aggregates.Image;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.MediaStorage;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@Service
public class ImageService {
    private static final Logger log = LoggerFactory.getLogger(ImageService.class);
    private final ImageRepository images;
    private final MediaStorage storage;
    private final TransactionTemplate transactions;
    private final TransactionTemplate reads;

    @Autowired
    public ImageService(ImageRepository images, MediaStorage storage, PlatformTransactionManager manager) {
        this.images = images; this.storage = storage; this.transactions = new TransactionTemplate(manager);
        this.reads = new TransactionTemplate(manager);
        reads.setReadOnly(true); reads.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public ImageService(ImageRepository images, MediaStorage storage) { this.images = images; this.storage = storage; this.transactions = null; this.reads = null; }

    public Image listing(UUID owner, MultipartFile file) { return listing(owner, file, null); }

    /** Storage and validation finish before borrowing a connection for the small insert. */
    public Image listing(UUID owner, MultipartFile file, MultipartFile thumb) {
        var image = prepare(owner, file, thumb, ImagePurpose.LISTING);
        try { return inTransaction(() -> attach(image)); }
        catch (RuntimeException e) { discard(image); throw e; }
    }

    /** A caller may prepare outside its domain transaction, then attach under its usual locks. */
    public Image prepare(UUID owner, MultipartFile file, MultipartFile thumb, ImagePurpose purpose) {
        var full = sanitize(file, thumb == null ? 0 : 1600);
        Sanitized small;
        try {
            small = thumb == null ? full : sanitize(thumb, 480);
        } catch (RuntimeException e) { full.close(); throw e; }
        var image = Image.upload(owner, purpose, full.contentType());
        try {
            if (!small.contentType().equals(full.contentType())) throw DomainException.invalid("image.format_invalid");
            storage.put(image.objectKey(), full.path(), full.contentType());
            if (image.hasVariants()) storage.put(image.thumbnailKey(), small.path(), small.contentType());
            return image;
        } catch (IOException e) { discard(image); throw unavailable(e); }
        catch (RuntimeException e) { discard(image); throw e; }
        finally { full.close(); if (small != full) small.close(); }
    }

    /** A private image with no thumbnail, reduced so its longest side fits {@code maxSide}. */
    public Image prepareScaled(UUID owner, MultipartFile file, ImagePurpose purpose, int maxSide) {
        var full = sanitize(file, maxSide);
        var image = Image.upload(owner, purpose, full.contentType());
        try {
            storage.put(image.objectKey(), full.path(), full.contentType());
            return image;
        } catch (IOException e) { discard(image); throw unavailable(e); }
        catch (RuntimeException e) { discard(image); throw e; }
        finally { full.close(); }
    }

    /** Insert in the caller's transaction; a failed commit also removes uploaded objects. */
    public Image attach(Image image) {
        images.insert(image);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) discard(image);
                    else if (status == STATUS_UNKNOWN) log.warn("No se pudo confirmar la transacción de una carga de imagen.");
                }
            });
        }
        return image;
    }

    /** Compatibility for domain callers that already own a transaction. */
    public Image save(UUID owner, MultipartFile file, ImagePurpose purpose) {
        var image = prepare(owner, file, null, purpose);
        try { return attach(image); }
        catch (RuntimeException e) { discard(image); throw e; }
    }

    public void discard(Image image) {
        for (var key : keys(image)) {
            try { storage.delete(key); }
            catch (IOException | RuntimeException e) { log.warn("No se pudo eliminar un objeto de una carga de imagen revertida."); }
        }
    }

    public Image find(UUID id, ImagePurpose purpose) {
        return images.findByIdAndPurpose(id, purpose).orElseThrow(() -> DomainException.notFound("image.not_found"));
    }

    /** Needs no database read. A receipt has no object under a public key, so its id ends in a 404 at the CDN. */
    public Optional<URI> publicUrl(UUID id, boolean thumbnail) {
        return storage.publicUrl(Image.listingKey(id, thumbnail));
    }

    public MediaStorage.StoredObject content(Image image) { return content(image, false); }
    public MediaStorage.StoredObject content(Image image, boolean thumbnail) {
        try {
            var object = storage.get(thumbnail ? image.thumbnailKey() : image.objectKey());
            return new MediaStorage.StoredObject(object.stream(), object.length(), image.contentType());
        } catch (NoSuchFileException e) { throw DomainException.notFound("image.not_found"); }
        catch (IOException e) { throw unavailable(e); }
    }

    public void removeListingPhotosOf(UUID owner) {
        var photos = images.listingPhotoKeysOf(owner);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                // Include an upload that committed after the initial scan but before the owner was anonymized.
                var keys = new java.util.LinkedHashSet<>(photos);
                try { keys.addAll(reads == null ? images.listingPhotoKeysOf(owner) : reads.execute(status -> images.listingPhotoKeysOf(owner))); }
                catch (RuntimeException e) { log.warn("No se pudo volver a consultar las fotos de una cuenta cerrada."); }
                for (var key : keys) {
                    removeAndPurge(key);
                    if (key.endsWith("/full")) removeAndPurge(key.substring(0, key.length()-4) + "thumb");
                }
            }
        });
    }

    private void removeAndPurge(String key) {
        try { storage.delete(key); storage.purge(key); }
        catch (IOException | RuntimeException e) { log.warn("No se pudo eliminar o purgar la foto {} de una cuenta cerrada.", key); }
    }

    /** The photo lock is also taken when publishing, so a cleanup cannot delete a photo being attached. */
    public void deleteOrphan(UUID id) {
        inTransaction(() -> {
            var image = images.findForUpdate(id);
            if (image.isPresent() && images.deleteIfOrphan(id)) {
                // Roll back the row on storage failure so the next maintenance run can retry.
                try { for (var key : keys(image.get())) { storage.delete(key); storage.purge(key); } }
                catch (IOException e) { throw unavailable(e); }
            }
            return null;
        });
    }

    private <T> T inTransaction(Supplier<T> action) { return transactions == null ? action.get() : transactions.execute(status -> action.get()); }
    private static List<String> keys(Image image) { return image.hasVariants() ? List.of(image.objectKey(), image.thumbnailKey()) : List.of(image.objectKey()); }
    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "storage.unavailable", cause);
    }

    public static Path normalize(MultipartFile file) { return sanitize(file, 0).path(); }

    private static Sanitized sanitize(MultipartFile file, int maxSide) {
        if (file == null || file.isEmpty() || file.getSize() > 5 * 1024 * 1024) throw DomainException.invalid("image.size_invalid");
        Path temporary = null;
        try {
            // Multipart bytes are bounded before allocation; no raster or metadata-sized allocation is performed.
            byte[] bytes;
            try (var input = file.getInputStream()) { bytes = input.readNBytes(5 * 1024 * 1024 + 1); }
            if (bytes.length > 5 * 1024 * 1024) throw DomainException.invalid("image.size_invalid");
            boolean jpeg = bytes.length >= 2 && bytes[0] == (byte)255 && bytes[1] == (byte)216;
            var sanitized = jpeg ? JpegSanitizer.sanitize(bytes, maxSide) : PngSanitizer.sanitize(bytes, maxSide);
            temporary = Files.createTempFile("upcx-sanitized-", jpeg ? ".jpg" : ".png");
            Files.write(temporary, sanitized);
            return new Sanitized(temporary, jpeg ? "image/jpeg" : "image/png");
        } catch (DomainException e) { throw e; }
        catch (IOException e) {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw unavailable(e);
        }
    }

    private record Sanitized(Path path, String contentType) implements AutoCloseable {
        @Override public void close() {
            try { Files.deleteIfExists(path); }
            catch (IOException e) { log.warn("No se pudo eliminar una imagen temporal saneada."); }
        }
    }
}
