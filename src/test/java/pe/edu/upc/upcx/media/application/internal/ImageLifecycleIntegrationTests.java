package pe.edu.upc.upcx.media.application.internal;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.scheduling.UnattachedImageCleanup;
import pe.edu.upc.upcx.media.infrastructure.storage.LocalMediaStorage;
import pe.edu.upc.upcx.testing.SyntheticImages;

/** Real PostgreSQL locks cover uploads finishing while an account is closing. */
@SpringBootTest
class ImageLifecycleIntegrationTests {
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager manager;
    @TempDir Path directory;
    UUID student;
    UUID listing;
    ImageService service;
    LocalMediaStorage files;

    @BeforeEach void createOwner() throws Exception {
        student = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,password_hash,verified) VALUES (?,?,'Synthetic owner','synthetic',true)")
            .params(student, "media-" + student + "@upc.edu.pe").update();
        files = new LocalMediaStorage(directory.toString());
        service = new ImageService(new ImageRepository(db), files, manager);
    }

    @AfterEach void removeData() {
        if (listing != null) {
            db.sql("DELETE FROM listing_images WHERE listing_id=?").param(listing).update();
            db.sql("DELETE FROM listings WHERE id=?").param(listing).update();
        }
        db.sql("DELETE FROM images WHERE owner_id=?").param(student).update();
        db.sql("DELETE FROM students WHERE id=?").param(student).update();
    }

    @Test void orphanCleanupWaitsForPublicationAndKeepsTheNowReferencedPhoto() throws Exception {
        var image = service.listing(student, photo());
        db.sql("UPDATE images SET created_at=now()-interval '2 days' WHERE id=?").param(image.id()).update();
        listing = UUID.randomUUID();
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var cleaning = new CountDownLatch(1);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var publish = workers.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                db.sql("SELECT id FROM images WHERE id=? FOR UPDATE").param(image.id()).query(UUID.class).single();
                locked.countDown(); await(release);
                db.sql("""
                    INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id)
                    VALUES (?,?,'Synthetic item','Synthetic description',10,'Monterrico','Libros','Usado',?)
                    """).params(listing, student, image.id()).update();
                db.sql("INSERT INTO listing_images(listing_id,image_id,position) VALUES (?,?,0)").params(listing, image.id()).update();
            }));
            assertTrue(locked.await(5, TimeUnit.SECONDS));
            var cleanup = workers.submit(() -> { cleaning.countDown(); service.deleteOrphan(image.id()); });
            assertTrue(cleaning.await(5, TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class, () -> cleanup.get(150, TimeUnit.MILLISECONDS));
            release.countDown(); publish.get(10, TimeUnit.SECONDS); cleanup.get(10, TimeUnit.SECONDS);
            assertEquals(1, db.sql("SELECT count(*) FROM images WHERE id=?").param(image.id()).query(Integer.class).single());
            try (var full = files.get(image.objectKey()); var thumb = files.get(image.thumbnailKey())) {
                assertTrue(full.length() > 0); assertTrue(thumb.length() > 0);
            }
        } finally { release.countDown(); }
    }

    @Test void closingRechecksPhotosThatWereUploadedAfterItsInitialScan() throws Exception {
        var scanned = new CountDownLatch(1); var uploaded = new CountDownLatch(1);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var closing = workers.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                service.removeListingPhotosOf(student);
                scanned.countDown(); await(uploaded);
                db.sql("UPDATE students SET verified=false,deleted_at=now() WHERE id=?").param(student).update();
            }));
            assertTrue(scanned.await(5, TimeUnit.SECONDS));
            var image = service.listing(student, photo());
            uploaded.countDown(); closing.get(10, TimeUnit.SECONDS);
            assertThrows(NoSuchFileException.class, () -> files.get(image.objectKey()));
            assertThrows(NoSuchFileException.class, () -> files.get(image.thumbnailKey()));
        } finally { uploaded.countDown(); }
    }

    @Test void anUploadWaitingForAnonymizationCannotInsertAfterTheOwnerIsDeleted() throws Exception {
        var locked = new CountDownLatch(1); var release = new CountDownLatch(1); var inserting = new CountDownLatch(1);
        service = new ImageService(new ImageRepository(db) {
            @Override public void insert(pe.edu.upc.upcx.media.domain.model.aggregates.Image image) { inserting.countDown(); super.insert(image); }
        }, files, manager);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var closing = workers.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                db.sql("UPDATE students SET verified=false,deleted_at=now() WHERE id=?").param(student).update();
                locked.countDown(); await(release);
            }));
            assertTrue(locked.await(5, TimeUnit.SECONDS));
            var failure = new AtomicReference<Throwable>();
            var upload = workers.submit(() -> {
                try { service.listing(student, photo()); }
                catch (Throwable e) { failure.set(e); }
            });
            assertTrue(inserting.await(5, TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class, () -> upload.get(150, TimeUnit.MILLISECONDS));
            release.countDown(); closing.get(10, TimeUnit.SECONDS); upload.get(10, TimeUnit.SECONDS);
            assertInstanceOf(ResponseStatusException.class, failure.get());
            assertEquals(401, ((ResponseStatusException)failure.get()).getStatusCode().value());
            assertEquals(0, db.sql("SELECT count(*) FROM images WHERE owner_id=?").param(student).query(Integer.class).single());
            try (var entries = java.nio.file.Files.walk(directory)) { assertEquals(0, entries.filter(java.nio.file.Files::isRegularFile).count()); }
        } finally { release.countDown(); }
    }

    @Test void cleanupRetriesARefusedPhotoWithoutHoldingBackTheRest() throws Exception {
        var refused = service.listing(student, photo());
        var removable = service.listing(student, photo());
        db.sql("UPDATE images SET created_at=now()-interval '2 days' WHERE owner_id=?").param(student).update();
        var outage = new LocalMediaStorage(directory.toString()) {
            @Override public void delete(String key) throws IOException {
                if (key.contains(refused.id().toString())) throw new IOException("synthetic outage");
                super.delete(key);
            }
        };
        var images = new ImageRepository(db);
        new UnattachedImageCleanup(images, new ImageService(images, outage, manager)).run();
        assertEquals(1, photos(refused.id()));
        assertEquals(0, photos(removable.id()));
        assertThrows(NoSuchFileException.class, () -> files.get(removable.objectKey()));
        new UnattachedImageCleanup(images, service).run();
        assertEquals(0, photos(refused.id()));
    }

    private int photos(UUID id) { return db.sql("SELECT count(*) FROM images WHERE id=?").param(id).query(Integer.class).single(); }

    private static MockMultipartFile photo() throws IOException {
        return new MockMultipartFile("file", "synthetic.png", "image/png", SyntheticImages.encoded("png"));
    }
    private static void await(CountDownLatch latch) {
        try { assertTrue(latch.await(10, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
}
