package pe.edu.upc.upcx;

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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = "upcx.mail-provider=smtp")
@Transactional
class DealRevisionIntegrationTests {
    @Autowired Marketplace market;
    @Autowired AuthService auth;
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
        listing = (UUID) market.publish(seller,new MarketController.ListingInput("Prueba de reprogramación",
            "Aviso sintético",new BigDecimal("65.00"),"Monterrico","Tecnología","Usado",image,null,null,null)).get("id");
        conversation = (UUID) market.contact(buyer,listing).get("id");
        mvc = MockMvcBuilders.standaloneSetup(new MarketController(market,auth))
            .setControllerAdvice(new ApiErrors()).build();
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

        market.transition(seller,conversation,"accept");
        assertEquals("proposed",deal().get("status"));
        assertEquals("available",listing().get("status"));
        assertConflict(() -> market.transition(seller,conversation,"confirm"));
        market.transition(buyer,conversation,"accept");
        assertEquals("agreed",deal().get("status"));
        assertEquals(original.get("id"),listing().get("reserved_deal_id"));
        market.transition(seller,conversation,"confirm");
        assertEquals("agreed",deal().get("status"));
        market.transition(buyer,conversation,"confirm");
        assertEquals("completed",deal().get("status"));
        assertEquals("sold",listing().get("status"));
    }

    @Test
    void buyerCanReviseSellerProposalWithoutReassigningOriginalAuthor() throws Exception {
        market.propose(seller,conversation,input("Biblioteca"));
        revise(buyerToken,new BigDecimal("57.00"),"Patio principal")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deal.proposer_id").value(seller.toString()))
            .andExpect(jsonPath("$.deal.buyer_accepted").value(true))
            .andExpect(jsonPath("$.deal.seller_accepted").value(false));
        market.transition(seller,conversation,"accept");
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
            market.transition(buyer,conversation,"confirm");
            market.transition(seller,conversation,"confirm");
        } else market.transition(buyer,conversation,"cancel");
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
        market.transition(buyerConfirms ? buyer : seller,conversation,"confirm");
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
        market.propose(outsider,competing,input("Patio"));
        market.transition(seller,competing,"accept");
        var reserved = listing().get("reserved_deal_id");
        assertConflict(() -> market.transition(buyer,conversation,"accept"));
        revise(buyerToken,new BigDecimal("50.00"),"Otra hora").andExpect(status().isConflict());
        assertEquals(reserved,listing().get("reserved_deal_id"));
        market.transition(seller,conversation,"cancel");
        assertEquals("reserved",listing().get("status"));
        assertEquals(reserved,listing().get("reserved_deal_id"));
        market.transition(seller,competing,"cancel");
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
        market.favorite(buyer,listing);
        proposeAndAgree();
        assertTrue(market.search("","","","","",null,null,"recent",100,0).items().stream().anyMatch(item -> listing.equals(item.get("id"))));
        market.transition(buyer,conversation,"confirm");
        market.transition(seller,conversation,"confirm");
        assertFalse(market.search("","","","","",null,null,"recent",100,0).items().stream().anyMatch(item -> listing.equals(item.get("id"))));
        assertEquals("sold",market.listing(buyer,listing).get("status"));
        assertTrue(market.ownListings(seller,100,0).stream().anyMatch(item -> listing.equals(item.get("id")) && "sold".equals(item.get("status"))));
        assertTrue(market.favorites(buyer,100,0).stream().anyMatch(item -> listing.equals(item.get("id")) && "sold".equals(item.get("status"))));
        assertEquals("sold",market.detail(buyer,conversation).get("listing_status"));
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
            .params(AuthService.hash(token),participant).update();
        return token;
    }
    private void proposeAndAgree() {
        market.propose(buyer,conversation,input("Biblioteca"));
        market.transition(seller,conversation,"accept");
    }
    private MarketController.DealInput input(String point) {
        return new MarketController.DealInput(new BigDecimal("60.00"),"Monterrico",point,OffsetDateTime.now().plusDays(1));
    }
    private org.springframework.test.web.servlet.ResultActions revise(String token, BigDecimal price, String point) throws Exception {
        var request = put(path()).contentType(MediaType.APPLICATION_JSON)
            .content(body("Monterrico",point,OffsetDateTime.now().plusDays(2),price.toPlainString()));
        if (token != null) request.header("Authorization","Bearer "+token);
        return mvc.perform(request);
    }
    private String path() { return "/api/conversations/"+conversation+"/deal"; }
    private String body(String campus, String point, OffsetDateTime at, String price) {
        return "{\"price\":"+price+",\"campus\":\""+campus+"\",\"meetingPoint\":\""+point+"\",\"meetingAt\":\""+at+"\"}";
    }
    private Map<String,Object> deal() { return market.row("SELECT * FROM deals WHERE conversation_id=?",conversation); }
    private Map<String,Object> listing() { return market.row("SELECT * FROM listings WHERE id=?",listing); }
    private void assertConflict(Runnable action) {
        assertEquals(409,assertThrows(ResponseStatusException.class,action::run).getStatusCode().value());
    }
}
