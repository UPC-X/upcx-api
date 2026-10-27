package pe.edu.upc.upcx.marketplace;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.edu.upc.upcx.testing.SyntheticTrades.terms;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;

/** Catalog flags and totals come from the complete filtered set, including the seller's active profile count. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
@Transactional
class CatalogSummaryIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcClient db;
    @Autowired AuthService auth;
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    MockMvc mvc;
    UUID seller, buyer, outsider;
    String sellerToken, buyerToken, outsiderToken;

    @BeforeEach
    void createSyntheticStudents() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); buyer = trades.student(); outsider = trades.student();
        sellerToken = auth.createSession(seller); buyerToken = auth.createSession(buyer); outsiderToken = auth.createSession(outsider);
    }

    @Test
    void ownStatusFiltersAndTotalDoNotDependOnTheCurrentPage() throws Exception {
        var available = trades.listing(seller, false);
        var paused = trades.listing(seller, false);
        var withdrawn = trades.listing(seller, false);
        listings.changeStatus(seller, paused, "paused");
        listings.withdraw(seller, withdrawn);
        trades.listing(outsider, false);
        mvc.perform(as(get("/api/me/listings?limit=1"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "3")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(get("/api/me/listings?status=available&limit=1"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1"))
            .andExpect(jsonPath("$[0].id").value(available.toString()));
        mvc.perform(as(get("/api/me/listings?status=paused&offset=5"), sellerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(as(get("/api/me/listings?status=withdrawn"), sellerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(withdrawn.toString()));
        mvc.perform(as(get("/api/me/listings?status=invalid"), sellerToken)).andExpect(status().isBadRequest());
    }

    @Test
    void favoriteFlagsAreSpecificToTheViewerAndFavoritesExposeTheirFullTotal() throws Exception {
        var first = trades.listing(seller, false);
        var second = trades.listing(seller, false);
        listings.favorite(buyer, first);
        listings.favorite(buyer, second);
        mvc.perform(as(get("/api/listings/" + first), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.is_favorite").value(true));
        mvc.perform(as(get("/api/listings/" + first), outsiderToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.is_favorite").value(false));
        mvc.perform(as(get("/api/listings?seller_id=" + seller + "&limit=1"), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "2"))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].is_favorite").value(true));
        mvc.perform(as(get("/api/me/favorites?limit=1&offset=1"), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "2"))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].is_favorite").value(true));
        listings.withdraw(seller, second);
        mvc.perform(as(get("/api/me/favorites?offset=8"), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "1")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void publicProfileCountsAvailableAndReservedButNotInactiveListings() throws Exception {
        trades.listing(seller, true);
        var reserved = trades.listing(seller, false);
        var paused = trades.listing(seller, false);
        var sold = trades.listing(seller, false);
        var withdrawn = trades.listing(seller, false);
        var conversation = trades.conversation(buyer, reserved);
        deals.propose(buyer, conversation, terms("Biblioteca"));
        deals.accept(seller, conversation, null, 1);
        listings.changeStatus(seller, paused, "paused");
        listings.changeStatus(seller, sold, "sold");
        listings.withdraw(seller, withdrawn);
        mvc.perform(as(get("/api/students/" + seller + "?limit=1"), buyerToken)).andExpect(status().isOk())
            .andExpect(jsonPath("$.active_listings_count").value(2));
        mvc.perform(as(get("/api/listings?seller_id=" + seller + "&limit=1"), buyerToken)).andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "2")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void sellerCanRepublishUsingTheirExistingPhotosWithoutUploadingAgain() throws Exception {
        var original = trades.listing(seller, false);
        var image = db.sql("SELECT image_id FROM listings WHERE id=?").param(original).query(UUID.class).single();
        listings.changeStatus(seller, original, "sold");
        mvc.perform(as(post("/api/listings"), sellerToken).contentType(MediaType.APPLICATION_JSON).content("""
            {"title":"Publicación renovada sintética","description":"Misma foto propia, nuevo aviso","price":0,
             "campus":"Monterrico","category":"Tecnología","condition":"Usado","imageIds":["%s"]}
            """.formatted(image))).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("available"))
            .andExpect(jsonPath("$.price").value(0))
            .andExpect(jsonPath("$.image_id").value(image.toString()))
            .andExpect(jsonPath("$.image_ids[0]").value(image.toString()))
            .andExpect(jsonPath("$.is_favorite").value(false));
    }

    @Test
    void completedDealTotalIncludesBothRolesAndIgnoresReviewPaginationAndOpenDeals() throws Exception {
        var sale = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, sale, terms("Biblioteca"));
        deals.accept(seller, sale, null, 1);
        deals.confirm(buyer, sale, null);
        deals.confirm(seller, sale, null);
        var purchase = trades.conversation(seller, trades.listing(outsider, false));
        deals.propose(seller, purchase, terms("Cafetería"));
        deals.accept(outsider, purchase, null, 1);
        deals.confirm(seller, purchase, null);
        deals.confirm(outsider, purchase, null);
        var open = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, open, terms("Entrada principal"));
        mvc.perform(as(get("/api/students/" + seller + "?limit=1&offset=100"), buyerToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sales_count").value(1))
            .andExpect(jsonPath("$.completed_deals_count").value(2));
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token).header("X-UPCX-Client", "mobile").header("Accept-Language", "es-419");
    }
}
