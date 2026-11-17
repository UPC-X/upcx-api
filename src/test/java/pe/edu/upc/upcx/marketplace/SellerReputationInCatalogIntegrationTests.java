package pe.edu.upc.upcx.marketplace;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingQueryService;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.ReviewCommandService;

/** A listing says how its seller has done in the deals closed inside UPC-X, and nothing else counts. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
@Transactional
class SellerReputationInCatalogIntegrationTests {
    @Autowired JdbcClient db;
    @Autowired ListingCommandService listings;
    @Autowired ListingQueryService catalog;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired ReviewCommandService reviews;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    UUID seller, buyer, listing;

    @BeforeEach
    void publish() {
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        seller = trades.student(); buyer = trades.student();
        listing = trades.listing(seller, true);
    }

    @Test
    void aSellerWithoutClosedDealsShowsZeroes() {
        assertReputation(catalog.listing(buyer, listing), "0", 0, 0);
        assertReputation(catalog.published(listing), "0", 0, 0);
        assertReputation(catalog.ownListings(seller, new Pagination(10, 0)).get(0), "0", 0, 0);
        assertReputation(catalog.ownPage(seller, "available", new Pagination(10, 0)).items().get(0), "0", 0, 0);
    }

    @Test
    void closedDealsAndTheirReviewsReachTheListingAndTheFavorites() {
        sell(buyer, 4);
        sell(trades.student(), 5);
        // A deal that fell through and a review the seller wrote say nothing about the seller.
        var other = trades.student();
        var thread = trades.conversation(other, listing);
        deals.propose(other, thread, SyntheticTrades.terms("Biblioteca"));
        deals.cancel(other, thread, null, "Cambio sintético");

        assertReputation(catalog.listing(buyer, listing), "4.50", 2, 2);
        assertReputation(catalog.published(listing), "4.50", 2, 2);
        assertReputation(catalog.ownPage(seller, "available", new Pagination(10, 0)).items().get(0), "4.50", 2, 2);
        listings.favorite(buyer, listing);
        assertReputation(catalog.favorites(buyer, new Pagination(10, 0)).get(0), "4.50", 2, 2);
        // The buyers' own reputation comes from the seller's reviews, not from what they wrote.
        var bought = trades.listing(buyer, true);
        assertReputation(catalog.listing(seller, bought), "5.00", 1, 0);
        var page = catalog.search(other, new SearchListingsQuery("", "", "", "", "", null, null, "recent", new Pagination(100, 0)), null);
        assertReputation(page.items().stream().filter(item -> listing.equals(item.get("id"))).findFirst().orElseThrow(), "4.50", 2, 2);
        assertReputation(page.items().stream().filter(item -> bought.equals(item.get("id"))).findFirst().orElseThrow(), "5.00", 1, 0);
    }

    @Test
    void repeatPurchasesCountAsSalesButOnlyTheLatestReviewPerAuthorCounts() {
        sell(buyer, 2);
        // now() is stable inside a transaction: make the first review explicitly older.
        db.sql("UPDATE reviews SET created_at=created_at-interval '1 second' WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?) AND reviewer_id=?")
            .params(listing, buyer).update();
        sell(buyer, 5);
        assertReputation(catalog.listing(buyer, listing), "5.00", 1, 2);
    }

    private void sell(UUID to, int stars) {
        var thread = trades.conversation(to, listing);
        deals.propose(to, thread, SyntheticTrades.terms("Biblioteca"));
        var deal = db.sql("SELECT id FROM deals WHERE conversation_id=? AND status='proposed'").param(thread).query(UUID.class).single();
        deals.accept(seller, thread, deal, 1);
        deals.confirm(to, thread, deal);
        deals.confirm(seller, thread, deal);
        reviews.review(to, thread, deal, stars, null);
        reviews.review(seller, thread, deal, 5, null);
    }

    private static void assertReputation(Map<String,Object> item, String rating, long reviews, long sales) {
        assertThat(new BigDecimal(item.get("seller_rating").toString())).isEqualByComparingTo(rating);
        assertThat(((Number) item.get("seller_review_count")).longValue()).isEqualTo(reviews);
        assertThat(((Number) item.get("seller_sales_count")).longValue()).isEqualTo(sales);
    }
}
