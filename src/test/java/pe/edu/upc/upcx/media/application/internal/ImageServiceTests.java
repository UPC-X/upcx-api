package pe.edu.upc.upcx.media.application.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.LocalMediaStorage;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.testing.SyntheticImages;

class ImageServiceTests {
    @TempDir Path temporary;

    static byte[] encoded(String format) throws Exception { return SyntheticImages.encoded(format); }

    private static MockMultipartFile file(byte[] bytes) { return new MockMultipartFile("file", "photo.png", "image/png", bytes); }

    @Test void acceptsActualJpegWithoutRasterEncodingDespiteFilenameAndDeclaredType() throws Exception {
        var original = encoded("jpeg");
        var image = new MockMultipartFile("file", "misleading.txt", "application/octet-stream", original);
        var normalized = ImageService.normalize(image);
        try {
            byte[] jpeg = Files.readAllBytes(normalized);
            assertArrayEquals(new byte[]{(byte)255,(byte)216}, Arrays.copyOf(jpeg,2));
            assertTrue(jpeg.length <= original.length);
            assertEquals(1, ImageIO.read(normalized.toFile()).getWidth());
        } finally { Files.deleteIfExists(normalized); }
    }

    @Test void rejectsCorruptPngAndNonImagesWithControlledBadRequest() throws Exception {
        assertBad(file(Arrays.copyOf(encoded("png"), 33)));
        assertBad(file("not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertBad(file(encoded("gif")));
        assertBad(file(new byte[0]));
        assertBad(file(new byte[5*1024*1024+1]));
    }

    @Test void rejectsExcessiveDimensionsBeforeDecompressingImage() throws Exception {
        var png = encoded("png");
        ByteBuffer.wrap(png).putInt(16, 20_000_001);
        var crc = new CRC32(); crc.update(png, 12, 17);
        ByteBuffer.wrap(png).putInt(29, (int)crc.getValue());
        var error = assertThrows(DomainException.class, () -> ImageService.normalize(file(png)));
        assertEquals(DomainException.Kind.INVALID, error.kind());
        assertEquals("image.too_large", error.code());
    }

    @Test void rejectsPngAdvertisingAChunkLargerThanTheUploadedFile() throws Exception {
        var png = encoded("png");
        ByteBuffer.wrap(png).putInt(8, Integer.MAX_VALUE);
        assertBad(file(png));
        ByteBuffer.wrap(png).putInt(8, -1);
        assertBad(file(png));
    }

    @Test void databaseInsertFailureDeletesStoredObject() throws Exception {
        var storage = new LocalMediaStorage(temporary.resolve("uploads").toString());
        var db = mock(JdbcClient.class);
        var statement = mock(JdbcClient.StatementSpec.class);
        when(db.sql(anyString())).thenReturn(statement);
        when(statement.params(any(Object[].class))).thenReturn(statement);
        when(statement.update()).thenThrow(new DataIntegrityViolationException("synthetic insert failure"));
        var images = new ImageService(new ImageRepository(db), storage);
        assertThrows(DataIntegrityViolationException.class, () -> images.listing(UUID.randomUUID(), file(encoded("png"))));
        try (var entries = Files.walk(temporary.resolve("uploads"))) {
            assertEquals(0, entries.filter(Files::isRegularFile).count());
        }
    }

    @Test void outerTransactionRollbackDeletesEvidenceObjectAndCommitRetainsListing() throws Exception {
        var storage = new LocalMediaStorage(temporary.resolve("uploads").toString());
        var db = mock(JdbcClient.class);
        var statement = mock(JdbcClient.StatementSpec.class);
        when(db.sql(anyString())).thenReturn(statement);
        when(statement.params(any(Object[].class))).thenReturn(statement);
        when(statement.update()).thenReturn(1);
        var images = new ImageService(new ImageRepository(db), storage);
        TransactionSynchronizationManager.initSynchronization();
        try {
            var image = images.save(UUID.randomUUID(), file(encoded("png")), ImagePurpose.PAYMENT_EVIDENCE);
            for (var synchronization : TransactionSynchronizationManager.getSynchronizations())
                synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            assertThrows(NoSuchFileException.class, () -> storage.get(image.objectKey()));
        } finally { TransactionSynchronizationManager.clearSynchronization(); }
        TransactionSynchronizationManager.initSynchronization();
        try {
            var image = images.listing(UUID.randomUUID(), file(encoded("png")));
            for (var synchronization : TransactionSynchronizationManager.getSynchronizations())
                synchronization.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            try (var object = storage.get(image.objectKey())) { assertTrue(object.length() > 0); }
        } finally { TransactionSynchronizationManager.clearSynchronization(); }
    }

    private static void assertBad(MockMultipartFile file) {
        assertEquals(DomainException.Kind.INVALID, assertThrows(DomainException.class, () -> ImageService.normalize(file)).kind());
    }
}
