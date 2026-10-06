package pe.edu.upc.upcx;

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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
class ImageService {
    private static final Logger log = LoggerFactory.getLogger(ImageService.class);
    private final JdbcClient db;
    private final MediaStorage storage;
    record Image(UUID id, UUID ownerId, String objectKey, String purpose) {}

    ImageService(JdbcClient db, MediaStorage storage) { this.db = db; this.storage = storage; }

    @Transactional
    public Image listing(UUID owner, MultipartFile file) { return save(owner, file, "listing"); }

    // Called within the listing upload or payment-evidence transaction.
    Image save(UUID owner, MultipartFile file, String purpose) {
        if (!List.of("listing", "payment_evidence").contains(purpose)) throw new IllegalArgumentException("Invalid image purpose");
        var id = UUID.randomUUID();
        var key = purpose + "/" + id + ".png";
        var normalized = normalize(file);
        try {
            storage.put(key, normalized);
            db.sql("INSERT INTO images(id,owner_id,content_type,object_key,purpose) VALUES (?,?,'image/png',?,?)")
                .params(id, owner, key, purpose).update();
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
        return new Image(id, owner, key, purpose);
    }

    Image find(UUID id, String purpose) {
        return db.sql("SELECT id,owner_id,object_key,purpose FROM images WHERE id=? AND purpose=?")
            .params(id, purpose).query(Image.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la imagen."));
    }

    MediaStorage.StoredObject content(Image image) {
        try { return storage.get(image.objectKey()); }
        catch (NoSuchFileException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la imagen."); }
        catch (IOException e) { throw unavailable(e); }
    }

    private void cleanup(String key, Exception original) {
        try { storage.delete(key); }
        catch (IOException e) {
            if (original != null) original.addSuppressed(e);
            log.warn("No se pudo eliminar un objeto de una carga de imagen revertida.");
        }
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El almacenamiento no está disponible. Intenta nuevamente.", cause);
    }

    // Serial decoding bounds peak memory on 512 MB development instances.
    static synchronized Path normalize(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) throw ApiErrors.bad("La imagen debe pesar hasta 5 MB.");
        checkPngChunkLengths(file);
        BufferedImage image;
        try (var stream = new MemoryCacheImageInputStream(file.getInputStream())) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if (!List.of("JPEG", "PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT)))
                    throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 20_000_000)
                    throw ApiErrors.bad("La imagen supera 20 megapíxeles.");
                image = reader.read(0);
                if (image == null) throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
            } finally { reader.dispose(); }
        } catch (ResponseStatusException e) { throw e; }
        catch (IOException | RuntimeException e) { throw ApiErrors.bad("Usa una imagen JPEG o PNG válida."); }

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
                if (remaining < 12) throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
                long length = Integer.toUnsignedLong(input.readInt());
                int type = input.readInt();
                if (length > remaining - 12) throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
                input.skipNBytes(length + 4); // Chunk content and CRC; no length-based allocation.
                remaining -= length + 12;
                if (type == 0x49454e44) return; // IEND; any trailing payload is stripped by re-encoding.
            }
        } catch (IOException e) { throw ApiErrors.bad("Usa una imagen JPEG o PNG válida."); }
    }
}
