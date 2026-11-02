package pe.edu.upc.upcx.media.application.internal;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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

    public ImageService(ImageRepository images, MediaStorage storage) { this.images = images; this.storage = storage; }

    @Transactional
    public Image listing(UUID owner, MultipartFile file) { return save(owner, file, ImagePurpose.LISTING); }

    // Called within the listing upload or payment-evidence transaction.
    public Image save(UUID owner, MultipartFile file, ImagePurpose purpose) {
        var image = Image.upload(owner, purpose);
        var key = image.objectKey();
        var normalized = normalize(file);
        try {
            storage.put(key, normalized);
            images.insert(image);
        } catch (IOException e) {
            cleanup(key, e);
            throw unavailable(e);
        } catch (RuntimeException e) {
            cleanup(key, e);
            throw e;
        } finally {
            try { Files.deleteIfExists(normalized); }
            catch (IOException e) { log.warn("No se pudo eliminar una imagen temporal normalizada."); }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) cleanup(key, null);
                    else if (status == STATUS_UNKNOWN) log.warn("No se pudo confirmar la transacción de una carga de imagen.");
                }
            });
        }
        return image;
    }

    public Image find(UUID id, ImagePurpose purpose) {
        return images.findByIdAndPurpose(id, purpose).orElseThrow(() -> DomainException.notFound("image.not_found"));
    }

    public MediaStorage.StoredObject content(Image image) {
        try { return storage.get(image.objectKey()); }
        catch (NoSuchFileException e) { throw DomainException.notFound("image.not_found"); }
        catch (IOException e) { throw unavailable(e); }
    }

    /**
     * A closed account's photos leave the bucket once the closing commits, so a rollback loses nothing. Their rows stay
     * because closed listings still reference them; asking for a removed object answers 404. A receipt is not touched:
     * it also belongs to the other person's closed deal.
     */
    public void removeListingPhotosOf(UUID owner) {
        var keys = images.listingPhotoKeysOf(owner);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                for (var key : keys) {
                    try { storage.delete(key); }
                    catch (IOException | RuntimeException e) { log.warn("No se pudo eliminar la foto {} de una cuenta cerrada.", key); }
                }
            }
        });
    }

    private void cleanup(String key, Exception original) {
        try { storage.delete(key); }
        catch (IOException e) {
            if (original != null) original.addSuppressed(e);
            log.warn("No se pudo eliminar un objeto de una carga de imagen revertida.");
        }
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "storage.unavailable", cause);
    }

    // Serial decoding bounds peak memory on 512 MB development instances.
    public static synchronized Path normalize(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) throw DomainException.invalid("image.size_invalid");
        checkPngChunkLengths(file);
        BufferedImage image;
        try (var stream = new MemoryCacheImageInputStream(file.getInputStream())) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw DomainException.invalid("image.format_invalid");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if (!List.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT)))
                    throw DomainException.invalid("image.format_invalid");
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 20_000_000)
                    throw DomainException.invalid("image.too_large");
                image = reader.read(0);
                if (image == null) throw DomainException.invalid("image.format_invalid");
            } finally { reader.dispose(); }
        } catch (DomainException e) { throw e; }
        catch (IOException | RuntimeException e) { throw DomainException.invalid("image.format_invalid"); }

        Path output = null;
        try {
            output = Files.createTempFile("upcx-normalized-", ".png");
            // A fresh PNG strips input metadata and embedded non-image payloads.
            if (!ImageIO.write(image, "png", output.toFile())) throw new IOException("PNG writer unavailable");
            return output;
        } catch (IOException e) {
            if (output != null) {
                try { Files.deleteIfExists(output); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            }
            throw unavailable(e);
        } finally { image.flush(); }
    }

    // Reject forged chunk lengths before ImageIO can allocate metadata buffers.
    private static void checkPngChunkLengths(MultipartFile file) {
        try (var input = new DataInputStream(new BufferedInputStream(file.getInputStream()))) {
            if (file.getSize() < 8 || input.readLong() != 0x89504e470d0a1a0aL) return;
            long remaining = file.getSize() - 8;
            while (remaining > 0) {
                if (remaining < 12) throw DomainException.invalid("image.format_invalid");
                long length = Integer.toUnsignedLong(input.readInt());
                int type = input.readInt();
                if (length > remaining - 12) throw DomainException.invalid("image.format_invalid");
                input.skipNBytes(length + 4); // Chunk content and CRC; no length-based allocation.
                remaining -= length + 12;
                if (type == 0x49454e44) return; // IEND; any trailing payload is stripped by re-encoding.
            }
        } catch (IOException e) { throw DomainException.invalid("image.format_invalid"); }
    }
}
