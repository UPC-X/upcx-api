package pe.edu.upc.upcx.transactions;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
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
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.domain.model.aggregates.Conversation;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.ConversationRepository;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.marketplace.domain.model.aggregates.Listing;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingDetails;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingRepository;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.domain.model.aggregates.Image;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.MediaStorage;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
import pe.edu.upc.upcx.media.interfaces.rest.ImageController;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.interfaces.rest.ApiErrors;
import pe.edu.upc.upcx.shared.interfaces.rest.Messages;
import pe.edu.upc.upcx.testing.SyntheticImages;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceCommandService;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceQueryService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.PaymentEvidenceRepository;
import pe.edu.upc.upcx.transactions.interfaces.rest.PaymentEvidenceController;

class PaymentEvidenceTests {
    @Test void existingEvidenceIsPrivateToParticipantsAndNeverExposedByListingImageRoute() throws Exception {
        UUID buyer = UUID.randomUUID(), seller = UUID.randomUUID(), outsider = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID(), listingId = UUID.randomUUID(), imageId = UUID.randomUUID(), evidenceId = UUID.randomUUID();
        var currentUser = new AtomicReference<UUID>();
        var iam = mock(IamContextFacade.class);
        when(iam.currentStudentId(any())).thenAnswer(invocation -> {
            var user = currentUser.get();
            if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required");
            return user;
        });
        // Completed and cancelled agreements keep participant-only historical access.
        var communication = participants(new Conversation(conversationId, listingId, buyer, seller));
        var evidences = mock(PaymentEvidenceRepository.class);
        when(evidences.metadata(evidenceId)).thenReturn(Map.of("id", evidenceId, "conversation_id", conversationId,
            "deal_id", UUID.randomUUID(), "author_id", buyer, "image_id", imageId, "created_at", Timestamp.from(Instant.now())));
        var imageRows = mock(ImageRepository.class);
        when(imageRows.findByIdAndPurpose(imageId, ImagePurpose.PAYMENT_EVIDENCE))
            .thenReturn(Optional.of(new Image(imageId, buyer, "private.png", ImagePurpose.PAYMENT_EVIDENCE)));
        when(imageRows.findByIdAndPurpose(imageId, ImagePurpose.LISTING)).thenReturn(Optional.empty());
        byte[] png = SyntheticImages.encoded("png");
        var reads = new AtomicInteger();
        var storage = new MediaStorage() {
            @Override public void put(String key, Path source) { fail("Read routes must not write storage"); }
            @Override public StoredObject get(String key) { reads.incrementAndGet(); return new StoredObject(new ByteArrayInputStream(png), png.length); }
            @Override public void delete(String key) { fail("Read routes must not delete storage"); }
        };
        var images = new ImageService(imageRows, storage);
        var evidence = new PaymentEvidenceQueryService(communication, new MediaContextFacade(images, imageRows), evidences);
        var mvc = MockMvcBuilders.standaloneSetup(new ImageController(iam, images), new PaymentEvidenceController(iam, null, evidence, null))
            .setControllerAdvice(new ApiErrors(new Messages(new StaticMessageSource()))).build();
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
        var communication = participants(new Conversation(conversationId, listingId, user, UUID.randomUUID()));
        var listings = mock(ListingRepository.class);
        when(listings.findForUpdate(listingId)).thenReturn(Optional.of(new Listing(listingId, UUID.randomUUID(),
            new ListingDetails("Aviso sintético", "Descripción sintética", new BigDecimal("30.00"), "Monterrico", "Libros", "Usado", "product", false),
            List.of(UUID.randomUUID()), ListingStatus.AVAILABLE, null)));
        var deals = mock(DealRepository.class);
        when(deals.findNamedForUpdate(conversationId, null)).thenReturn(Optional.empty());
        var media = mock(MediaContextFacade.class);
        var evidences = mock(PaymentEvidenceRepository.class);
        var evidence = new PaymentEvidenceCommandService(communication, new MarketplaceContextFacade(listings), media, deals, evidences, event -> {});
        var error = assertThrows(DomainException.class, () -> evidence.upload(user, conversationId, null, null, PaymentDetails.of("yape", "30.00", null),
            new MockMultipartFile("file", "receipt.png", "image/png", SyntheticImages.encoded("png"))));
        assertEquals(DomainException.Kind.CONFLICT, error.kind());
        verifyNoInteractions(media, evidences);
    }

    private static CommunicationContextFacade participants(Conversation conversation) {
        var conversations = mock(ConversationRepository.class);
        when(conversations.findById(conversation.id())).thenReturn(Optional.of(conversation));
        return new CommunicationContextFacade(new ConversationCommandService(conversations, null, null), null, conversations, null);
    }
}
