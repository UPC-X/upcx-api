package pe.edu.upc.upcx;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class PaymentEvidenceTests {
    @Test void existingEvidenceIsPrivateToParticipantsAndNeverExposedByListingImageRoute() throws Exception {
        UUID buyer = UUID.randomUUID(), seller = UUID.randomUUID(), outsider = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID(), imageId = UUID.randomUUID(), evidenceId = UUID.randomUUID();
        var currentUser = new AtomicReference<UUID>();
        var auth = mock(AuthService.class);
        when(auth.current(any())).thenAnswer(invocation -> {
            var user = currentUser.get();
            if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Inicia sesión.");
            return new AuthService.Student(user, "synthetic@upc.edu.pe", "Synthetic", "unused", true, null, null, null, "es", null);
        });
        var db = mock(JdbcClient.class);
        var conversationStatement = statement(db, "SELECT c.");
        var conversationRows = mock(JdbcClient.ResultQuerySpec.class);
        when(conversationStatement.query()).thenReturn(conversationRows);
        // Completed and cancelled agreements keep participant-only historical access.
        when(conversationRows.listOfRows()).thenReturn(List.of(Map.of("buyer_id", buyer, "seller_id", seller, "listing_status", "sold")));
        var evidenceStatement = statement(db, "SELECT id,conversation_id,deal_id,author_id,image_id,created_at FROM payment_evidences");
        var evidenceRows = mock(JdbcClient.ResultQuerySpec.class);
        when(evidenceStatement.query()).thenReturn(evidenceRows);
        when(evidenceRows.listOfRows()).thenReturn(List.of(Map.of("id", evidenceId, "conversation_id", conversationId,
            "deal_id", UUID.randomUUID(), "author_id", buyer, "image_id", imageId, "created_at", Timestamp.from(Instant.now()))));
        var imageStatement = mock(JdbcClient.StatementSpec.class);
        when(db.sql(startsWith("SELECT id,owner_id,object_key,purpose FROM images"))).thenReturn(imageStatement);
        var privateStatement = mock(JdbcClient.StatementSpec.class);
        var publicStatement = mock(JdbcClient.StatementSpec.class);
        when(imageStatement.params(imageId, "payment_evidence")).thenReturn(privateStatement);
        when(imageStatement.params(imageId, "listing")).thenReturn(publicStatement);
        @SuppressWarnings("unchecked") var privateRows = (JdbcClient.MappedQuerySpec<ImageService.Image>) mock(JdbcClient.MappedQuerySpec.class);
        @SuppressWarnings("unchecked") var publicRows = (JdbcClient.MappedQuerySpec<ImageService.Image>) mock(JdbcClient.MappedQuerySpec.class);
        when(privateStatement.query(ImageService.Image.class)).thenReturn(privateRows);
        when(publicStatement.query(ImageService.Image.class)).thenReturn(publicRows);
        when(privateRows.optional()).thenReturn(Optional.of(new ImageService.Image(imageId, buyer, "private.png", "payment_evidence")));
        when(publicRows.optional()).thenReturn(Optional.empty());
        byte[] png = ImageServiceTests.encoded("png");
        var reads = new AtomicInteger();
        var storage = new MediaStorage() {
            @Override public void put(String key, Path source) { fail("Read routes must not write storage"); }
            @Override public StoredObject get(String key) { reads.incrementAndGet(); return new StoredObject(new ByteArrayInputStream(png), png.length); }
            @Override public void delete(String key) { fail("Read routes must not delete storage"); }
        };
        var images = new ImageService(db, storage);
        var evidence = new PaymentEvidenceService(new Marketplace(db), db, images);
        var mvc = MockMvcBuilders.standaloneSetup(new ImageController(auth, images), new PaymentEvidenceController(auth, evidence))
            .setControllerAdvice(new ApiErrors()).build();
        mvc.perform(get("/api/payment-evidences/"+evidenceId+"/image")).andExpect(status().isUnauthorized());
        currentUser.set(outsider);
        mvc.perform(get("/api/payment-evidences/"+evidenceId+"/image")).andExpect(status().isForbidden());
        mvc.perform(get("/api/conversations/"+conversationId+"/payment-evidences")).andExpect(status().isForbidden());
        assertEquals(0, reads.get());
        currentUser.set(buyer);
        mvc.perform(get("/api/payment-evidences/"+evidenceId+"/image")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store")).andExpect(content().bytes(png));
        currentUser.set(seller);
        mvc.perform(get("/api/payment-evidences/"+evidenceId+"/image")).andExpect(status().isOk());
        mvc.perform(get("/api/conversations/"+conversationId+"/payment-evidences")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/images/"+imageId)).andExpect(status().isNotFound());
        assertEquals(2, reads.get());
    }

    @Test void uploadingWithoutAnAcceptedDealReturnsConflictBeforeWritingMedia() throws Exception {
        UUID user = UUID.randomUUID(), conversationId = UUID.randomUUID(), listingId = UUID.randomUUID();
        var db = mock(JdbcClient.class);
        var conversationStatement = statement(db, "SELECT c.");
        var conversationRows = mock(JdbcClient.ResultQuerySpec.class);
        when(conversationStatement.query()).thenReturn(conversationRows);
        when(conversationRows.listOfRows()).thenReturn(List.of(Map.of("buyer_id", user, "seller_id", UUID.randomUUID(), "listing_id", listingId)));
        var listingStatement = statement(db, "SELECT * FROM listings WHERE id=? FOR UPDATE");
        var listingRows = mock(JdbcClient.ResultQuerySpec.class);
        when(listingStatement.query()).thenReturn(listingRows);
        when(listingRows.listOfRows()).thenReturn(List.of(Map.of("id", listingId)));
        var dealStatement = statement(db, "SELECT * FROM deals WHERE conversation_id=? FOR UPDATE");
        var dealRows = mock(JdbcClient.ResultQuerySpec.class);
        when(dealStatement.query()).thenReturn(dealRows);
        when(dealRows.listOfRows()).thenReturn(List.of());
        var images = mock(ImageService.class);
        var evidence = new PaymentEvidenceService(new Marketplace(db), db, images);
        var error = assertThrows(ResponseStatusException.class, () -> evidence.upload(user, conversationId,
            new MockMultipartFile("file", "receipt.png", "image/png", ImageServiceTests.encoded("png"))));
        assertEquals(409, error.getStatusCode().value());
        verifyNoInteractions(images);
    }

    private static JdbcClient.StatementSpec statement(JdbcClient db, String prefix) {
        var result = mock(JdbcClient.StatementSpec.class);
        when(db.sql(startsWith(prefix))).thenReturn(result);
        when(result.param(any())).thenReturn(result);
        when(result.params(any(Object[].class))).thenReturn(result);
        return result;
    }
}
