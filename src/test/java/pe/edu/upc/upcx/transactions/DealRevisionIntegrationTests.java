package pe.edu.upc.upcx.transactions;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.SessionToken;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingQueryService;
import pe.edu.upc.upcx.marketplace.domain.model.commands.SaveListingCommand;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;
import pe.edu.upc.upcx.shared.interfaces.rest.ApiErrors;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.interfaces.rest.DealController;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
@Transactional
class DealRevisionIntegrationTests {
    @Autowired ListingCommandService listings;
    @Autowired ListingQueryService catalog;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired DealController controller;
    @Autowired ApiErrors errors;
    @Autowired JdbcClient db;
    @MockitoBean OtpMailer mail;
    MockMvc mvc;
    UUID seller, buyer, outsider, listing, conversation;
    String sellerToken, buyerToken, outsiderToken;

    @BeforeEach
    void createIsolatedParticipantsAndListing() {
        seller = participant(); buyer = participant(); outsider = participant();
        sellerToken = session(seller); buyerToken = session(buyer); outsiderToken = session(outsider);
        var image = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key) VALUES (?,?,?,?)")
            .params(image,seller,"image/png",image+".png").update();
        listing = listings.publish(seller,new SaveListingCommand("Prueba de reprogramación",
            "Aviso sintético",new BigDecimal("65.00"),"Monterrico","Tecnología","Usado",image,null,null,null));
        conversations.contact(buyer,listing);
        conversation = (UUID) inbox.opened(listing,buyer).get("id");
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(errors).build();
    }

    @Test
    void revisionReleasesReservationAndRequiresCounterpartConsentToTheNewTerms() throws Exception {
        proposeAndAgree();
        var original = deal();
        revise(sellerToken,new BigDecimal("58.00"),"Biblioteca, segundo piso")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deal.id").value(original.get("id").toString()))
            .andExpect(jsonPath("$.deal.proposer_id").value(buyer.toString()))
            .andExpect(jsonPath("$.deal.status").value("proposed"))
            .andExpect(jsonPath("$.deal.buyer_accepted").value(false))
            .andExpect(jsonPath("$.deal.seller_accepted").value(true))
            .andExpect(jsonPath("$.deal.buyer_confirmed").value(false))
            .andExpect(jsonPath("$.deal.seller_confirmed").value(false));
        assertEquals("available",listing().get("status"));
        assertNull(listing().get("reserved_deal_id"));
        assertEquals(new BigDecimal("58.00"),deal().get("price"));
        assertEquals("Biblioteca, segundo piso",deal().get("meeting_point"));

        deals.transition(seller,conversation,"accept");
        assertEquals("proposed",deal().get("status"));
        assertEquals("available",listing().get("status"));
        assertConflict(() -> deals.transition(seller,conversation,"confirm"));
        deals.transition(buyer,conversation,"accept");
        assertEquals("agreed",deal().get("status"));
        assertEquals(original.get("id"),listing().get("reserved_deal_id"));
        deals.transition(seller,conversation,"confirm");
        assertEquals("agreed",deal().get("status"));
        deals.transition(buyer,conversation,"confirm");
        assertEquals("completed",deal().get("status"));
        assertEquals("sold",listing().get("status"));
    }

    @Test
    void buyerCanReviseSellerProposalWithoutReassigningOriginalAuthor() throws Exception {
        deals.propose(seller,conversation,terms("Biblioteca"));
        revise(buyerToken,new BigDecimal("57.00"),"Patio principal")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deal.proposer_id").value(seller.toString()))
            .andExpect(jsonPath("$.deal.buyer_accepted").value(true))
            .andExpect(jsonPath("$.deal.seller_accepted").value(false));
        deals.transition(seller,conversation,"accept");
        assertEquals("agreed",deal().get("status"));
    }

    @Test
    void missingSessionAndOutsiderCannotReviseAnEncounter() throws Exception {
        proposeAndAgree();
        var before = deal();
        revise(null,new BigDecimal("50.00"),"Patio").andExpect(status().isUnauthorized());
        revise(outsiderToken,new BigDecimal("50.00"),"Patio").andExpect(status().isForbidden());
        assertEquals(before,deal());
        assertEquals(before.get("id"),listing().get("reserved_deal_id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"completed","cancelled"})
    void terminalAgreementsRejectRevision(String terminal) throws Exception {
        proposeAndAgree();
        if (terminal.equals("completed")) {
            deals.transition(buyer,conversation,"confirm");
            deals.transition(seller,conversation,"confirm");
        } else deals.transition(buyer,conversation,"cancel");
        var before = deal();
        var listingBefore = listing();
        revise(sellerToken,new BigDecimal("50.00"),"Patio").andExpect(status().isConflict());
        assertEquals(before,deal());
        assertEquals(listingBefore,listing());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true,false})
    void declaredDeliveryCannotBeErasedByRescheduling(boolean buyerConfirms) throws Exception {
        proposeAndAgree();
        deals.transition(buyerConfirms ? buyer : seller,conversation,"confirm");
        var before = deal();
        revise(buyerConfirms ? sellerToken : buyerToken,new BigDecimal("50.00"),"Patio")
            .andExpect(status().isConflict());
        assertEquals(before,deal());
        assertEquals(before.get("id"),listing().get("reserved_deal_id"));
    }

    @Test
    void revisionCannotStealOrReleaseAnotherConversationsReservation() throws Exception {
        proposeAndAgree();
        var competing = (UUID) db.sql("INSERT INTO conversations(id,listing_id,buyer_id) VALUES (?,?,?) RETURNING id")
            .params(UUID.randomUUID(),listing,outsider).query(UUID.class).single();
        revise(sellerToken,new BigDecimal("58.00"),"Biblioteca nueva").andExpect(status().isOk());
        deals.propose(outsider,competing,terms("Patio"));
        deals.transition(seller,competing,"accept");
        var reserved = listing().get("reserved_deal_id");
        assertConflict(() -> deals.transition(buyer,conversation,"accept"));
        revise(buyerToken,new BigDecimal("50.00"),"Otra hora").andExpect(status().isConflict());
        assertEquals(reserved,listing().get("reserved_deal_id"));
        deals.transition(seller,conversation,"cancel");
        assertEquals("reserved",listing().get("status"));
        assertEquals(reserved,listing().get("reserved_deal_id"));
        deals.transition(seller,competing,"cancel");
        assertEquals("available",listing().get("status"));
        assertNull(listing().get("reserved_deal_id"));
    }

    @Test
    void invalidRevisionsPreserveTermsAndReservation() throws Exception {
        proposeAndAgree();
        var before = deal();
        mvc.perform(put(path()).header("Authorization","Bearer "+sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content(body("Villa","Patio",OffsetDateTime.now().plusDays(1),"50.00")))
            .andExpect(status().isBadRequest());
        mvc.perform(put(path()).header("Authorization","Bearer "+sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content(body("Monterrico","Patio",OffsetDateTime.now().minusDays(1),"50.00")))
            .andExpect(status().isBadRequest());
        for (var price : new String[] {"0","-1","50.001"}) {
            mvc.perform(put(path()).header("Authorization","Bearer "+sellerToken).contentType(MediaType.APPLICATION_JSON)
                .content(body("Monterrico","Patio",OffsetDateTime.now().plusDays(1),price)))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(put(path()).header("Authorization","Bearer "+sellerToken).contentType(MediaType.APPLICATION_JSON)
            .content(body("Monterrico"," ",OffsetDateTime.now().plusDays(1),"50.00")))
            .andExpect(status().isBadRequest());
        assertEquals(before,deal());
        assertEquals(before.get("id"),listing().get("reserved_deal_id"));
    }

    @Test
    void soldListingLeavesActiveCatalogButRemainsInOwnerFavoritesAndHistory() {
        listings.favorite(buyer,listing);
        proposeAndAgree();
        assertTrue(activeCatalogHasListing());
        deals.transition(buyer,conversation,"confirm");
        deals.transition(seller,conversation,"confirm");
        assertFalse(activeCatalogHasListing());
        var page = new Pagination(100,0);
        assertEquals("sold",catalog.listing(buyer,listing).get("status"));
        assertTrue(catalog.ownListings(seller,page).stream().anyMatch(item -> listing.equals(item.get("id")) && "sold".equals(item.get("status"))));
        assertTrue(catalog.favorites(buyer,page).stream().anyMatch(item -> listing.equals(item.get("id")) && "sold".equals(item.get("status"))));
        assertEquals("sold",inbox.detail(buyer,conversation).get("listing_status"));
    }

    private boolean activeCatalogHasListing() {
        return catalog.search(new SearchListingsQuery("","","","","",null,null,"recent",new Pagination(100,0))).items().stream()
            .anyMatch(item -> listing.equals(item.get("id")));
    }
    private UUID participant() {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,password_hash,verified) VALUES (?,?,?,'unused',true)")
            .params(id,"synthetic-deal-"+id+"@upc.edu.pe","Estudiante sintético").update();
        return id;
    }
    private String session(UUID participant) {
        var token = UUID.randomUUID().toString();
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?,now()+interval '1 hour')")
            .params(new SessionToken(token).digest(),participant).update();
        return token;
    }
    private void proposeAndAgree() {
        deals.propose(buyer,conversation,terms("Biblioteca"));
        deals.transition(seller,conversation,"accept");
    }
    private DealTerms terms(String point) {
        return new DealTerms(new BigDecimal("60.00"),"Monterrico",point,OffsetDateTime.now().plusDays(1));
    }
    private ResultActions revise(String token, BigDecimal price, String point) throws Exception {
        var request = put(path()).contentType(MediaType.APPLICATION_JSON)
            .content(body("Monterrico",point,OffsetDateTime.now().plusDays(2),price.toPlainString()));
        if (token != null) request.header("Authorization","Bearer "+token);
        return mvc.perform(request);
    }
    private String path() { return "/api/conversations/"+conversation+"/deal"; }
    private String body(String campus, String point, OffsetDateTime at, String price) {
        return "{\"price\":"+price+",\"campus\":\""+campus+"\",\"meetingPoint\":\""+point+"\",\"meetingAt\":\""+at+"\"}";
    }
    private Map<String,Object> deal() { return JdbcRows.single(db,"SELECT * FROM deals WHERE conversation_id=?",conversation); }
    private Map<String,Object> listing() { return JdbcRows.single(db,"SELECT * FROM listings WHERE id=?",listing); }
    private void assertConflict(Runnable action) {
        assertEquals(DomainException.Kind.CONFLICT,assertThrows(DomainException.class,action::run).kind());
    }
}
