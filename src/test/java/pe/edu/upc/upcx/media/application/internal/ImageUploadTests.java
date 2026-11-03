package pe.edu.upc.upcx.media.application.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.LocalMediaStorage;
import pe.edu.upc.upcx.media.infrastructure.storage.MediaStorage;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

class ImageUploadTests {
    @TempDir Path temporary;

    @Test void variantBytesReachStorageBeforeOpeningTheInsertTransaction() throws Exception {
        var database = mock(ImageRepository.class);
        var files = new LocalMediaStorage(temporary.toString());
        var writes = new AtomicInteger();
        var storage = new MediaStorage() {
            @Override public void put(String key, Path source) throws IOException {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "No connection or locks during upload");
                writes.incrementAndGet(); files.put(key, source);
            }
            @Override public StoredObject get(String key) throws IOException { return files.get(key); }
            @Override public void delete(String key) throws IOException { files.delete(key); }
        };
        doAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(), "Insert is atomic");
            return null;
        }).when(database).insert(any());
        var service = new ImageService(database, storage, transactions());
        var image = service.listing(UUID.randomUUID(), jpeg(100, 50), jpeg(20, 10));
        assertEquals("image/jpeg", image.contentType()); assertEquals(2, writes.get());
        assertTrue(image.hasVariants());
        try (var full = service.content(image); var thumb = service.content(image, true)) {
            assertEquals(100, ImageIO.read(full.stream()).getWidth());
            assertEquals(20, ImageIO.read(thumb.stream()).getWidth());
        }
    }

    @Test void failedThumbnailUploadDeletesBothPotentialObjectsWithoutInsertingARow() throws Exception {
        var database = mock(ImageRepository.class);
        var storage = mock(MediaStorage.class);
        doAnswer(invocation -> { if (((String)invocation.getArgument(0)).endsWith("/thumb")) throw new IOException("synthetic thumbnail failure"); return null; })
            .when(storage).put(anyString(), any(Path.class), anyString());
        var service = new ImageService(database, storage);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> service.listing(UUID.randomUUID(), jpeg(100, 50), jpeg(20, 10)));
        verify(storage).delete(endsWith("/full")); verify(storage).delete(endsWith("/thumb"));
        verifyNoInteractions(database);
    }

    @Test void invalidVariantDimensionsAreRejectedBeforeStorage() throws Exception {
        var database = mock(ImageRepository.class); var storage = mock(MediaStorage.class);
        var service = new ImageService(database, storage);
        assertEquals("image.too_large", assertThrows(DomainException.class,
            () -> service.listing(UUID.randomUUID(), jpeg(1601, 10), jpeg(20, 10))).code());
        assertEquals("image.too_large", assertThrows(DomainException.class,
            () -> service.listing(UUID.randomUUID(), jpeg(100, 50), jpeg(481, 10))).code());
        verifyNoInteractions(storage, database);
    }

    private static MockMultipartFile jpeg(int width, int height) throws IOException {
        var encoded = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpeg", encoded);
        return new MockMultipartFile("file", "synthetic.jpg", "image/jpeg", encoded.toByteArray());
    }

    private static AbstractPlatformTransactionManager transactions() {
        return new AbstractPlatformTransactionManager() {
            @Override protected Object doGetTransaction() { return new Object(); }
            @Override protected void doBegin(Object transaction, TransactionDefinition definition) {}
            @Override protected void doCommit(DefaultTransactionStatus status) {}
            @Override protected void doRollback(DefaultTransactionStatus status) {}
        };
    }
}
