package pe.edu.upc.upcx.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.marketplace.application.internal.ListingQueryService;
import pe.edu.upc.upcx.marketplace.domain.model.commands.SaveListingCommand;
import pe.edu.upc.upcx.marketplace.domain.model.queries.SearchListingsQuery;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.ReputationQueryService;
import pe.edu.upc.upcx.transactions.application.internal.ReviewCommandService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

/** Photos and status of a listing, then the conversation and the completed deal that follow from it. */
@SpringBootTest
class MarketV03bIntegrationTests {
    @Autowired ListingCommandService listingCommands;
    @Autowired ListingQueryService catalog;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired ReviewCommandService reviews;
    @Autowired ReputationQueryService reputation;
    @Autowired JdbcClient db;
    private final List<UUID> students = new ArrayList<>();
    private final List<UUID> listings = new ArrayList<>();

    @AfterEach
    void cleanSyntheticData() {
        for (var listing : listings) {
            db.sql("UPDATE listings SET reserved_deal_id=NULL WHERE id=?").param(listing).update();
            db.sql("DELETE FROM reviews WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)").param(listing).update();
            db.sql("DELETE FROM deal_events WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)").param(listing).update();
            db.sql("DELETE FROM deals WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM conversation_reads WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM conversations WHERE listing_id=?").param(listing).update();
            db.sql("DELETE FROM listings WHERE id=?").param(listing).update();
        }
        listings.clear();
        for (var id : students) {
            db.sql("DELETE FROM sessions WHERE student_id=?").param(id).update();
            db.sql("DELETE FROM images WHERE owner_id=?").param(id).update();
            db.sql("DELETE FROM students WHERE id=?").param(id).update();
        }
        students.clear();
    }

    UUID student() {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,verified,campus) VALUES (?,?,?,true,'Monterrico')")
            .params(id, "mercado-" + id + "@upc.edu.pe", "Estudiante Sintético").update();
        SyntheticTrades.acceptTerms(db, id);
        students.add(id);
        return id;
    }

    UUID photo(UUID owner) {
        var image = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key) VALUES (?,?,'image/jpeg',?)")
            .params(image, owner, image + ".jpg").update();
        return image;
    }

    static String token() {
        return "tok" + UUID.randomUUID().toString().substring(0, 8);
    }

    static SaveListingCommand input(String token, List<UUID> photos) {
        return new SaveListingCommand("Aviso " + token, "Descripción " + token, new BigDecimal("30.00"),
            "Monterrico", "Libros", "Usado", null, photos, "product", false);
    }

    UUID publish(UUID seller, String token, List<UUID> photos) {
        var listing = listingCommands.publish(seller, input(token, photos));
        listings.add(listing);
        return listing;
    }

    UUID contact(UUID buyer, UUID listing) {
        conversations.contact(buyer, listing);
        return (UUID) inbox.opened(listing, buyer).get("id");
    }

    List<Map<String,Object>> search(String token) {
        return catalog.search(new SearchListingsQuery(token, "", "", "", "", null, null, "recent", new Pagination(20, 0))).items();
    }

    long unread(UUID user, UUID conversation) {
        return inbox.inbox(user, new Pagination(100, 0)).stream().filter(c -> conversation.equals(c.get("id")))
            .findFirst().map(c -> ((Number) c.get("unread_count")).longValue()).orElseThrow();
    }

    @Test
    @SuppressWarnings("unchecked")
    void firstPhotoIsTheCoverAndTheOrderSurvivesEdits() {
        var seller = student();
        var first = photo(seller);
        var second = photo(seller);
        var token = token();
        var listing = publish(seller, token, List.of(first, second));

        assertThat(catalog.listing(seller, listing).get("image_id")).isEqualTo(first);
        assertThat((List<UUID>) catalog.listing(seller, listing).get("image_ids")).containsExactly(first, second);

        listingCommands.update(seller, listing, input(token, List.of(second, first)));
        var updated = catalog.listing(seller, listing);
        assertThat(updated.get("image_id")).isEqualTo(second);
        assertThat((List<UUID>) updated.get("image_ids")).containsExactly(second, first);
    }

    @Test
    void photosAreFiveDistinctOwnPhotosAndTheCoverComesFirst() {
        var seller = student();
        var other = student();
        var token = token();
        var photos = new ArrayList<UUID>();
        for (int i = 0; i < 6; i++) photos.add(photo(seller));

        assertThatThrownBy(() -> publish(seller, token, photos)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> publish(seller, token, List.of(photos.get(0), photos.get(0)))).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> publish(seller, token, List.of(photo(other)))).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> listingCommands.publish(seller, new SaveListingCommand("Aviso " + token, "Descripción",
            new BigDecimal("30.00"), "Monterrico", "Libros", "Usado", photos.get(1), List.of(photos.get(0)), "product", false)))
            .isInstanceOf(DomainException.class);
    }

    @Test
    void pausedListingsLeaveTheCatalogAndCannotStartConversations() {
        var seller = student();
        var buyer = student();
        var token = token();
        var listing = publish(seller, token, List.of(photo(seller)));

        listingCommands.changeStatus(seller, listing, "paused");
        assertThat(search(token)).isEmpty();
        assertThat(catalog.listing(seller, listing).get("status")).isEqualTo("paused");
        assertThatThrownBy(() -> conversations.contact(buyer, listing)).isInstanceOf(DomainException.class);

        listingCommands.changeStatus(seller, listing, "available");
        assertThat(search(token)).hasSize(1);
    }

    @Test
    void sellersCannotReopenSoldListingsOrSetReservationsByHand() {
        var seller = student();
        var listing = publish(seller, token(), List.of(photo(seller)));

        listingCommands.changeStatus(seller, listing, "sold");
        assertThat(catalog.listing(seller, listing).get("status")).isEqualTo("sold");
        assertThatThrownBy(() -> listingCommands.changeStatus(seller, listing, "available")).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> listingCommands.changeStatus(seller, listing, "reserved")).isInstanceOf(DomainException.class);
    }

    @Test
    void unreadCountsOnlyTheCounterpartMessagesAfterTheLastRead() {
        var seller = student();
        var buyer = student();
        var listing = publish(seller, token(), List.of(photo(seller)));
        var conversation = contact(buyer, listing);

        conversations.post(buyer, conversation, "Hola, ¿sigue disponible?");
        conversations.post(buyer, conversation, "¿Podemos vernos mañana?");
        assertThat(unread(seller, conversation)).isEqualTo(2L);
        assertThat(unread(buyer, conversation)).isZero();
        assertThat(inbox.inbox(seller, new Pagination(100, 0)).get(0).get("last_message")).isEqualTo("¿Podemos vernos mañana?");

        conversations.markRead(seller, conversation);
        assertThat(unread(seller, conversation)).isZero();

        conversations.post(buyer, conversation, "¿A qué hora?");
        assertThat(unread(seller, conversation)).isEqualTo(1L);
        conversations.post(seller, conversation, "A las 2 pm.");
        assertThat(unread(buyer, conversation)).isEqualTo(1L);
        // Replying does not mark the thread as read; the client calls /read when it shows the messages.
        assertThat(unread(seller, conversation)).isEqualTo(1L);
        conversations.markRead(seller, conversation);
        assertThat(unread(seller, conversation)).isZero();
    }

    @Test
    void completedDealsShowInEachHistoryAndFeedTheRatingBreakdown() {
        var seller = student();
        var buyer = student();
        var listing = publish(seller, token(), List.of(photo(seller)));
        var conversation = contact(buyer, listing);
        deals.propose(buyer, conversation, new DealTerms(new BigDecimal("30.00"), "Monterrico", "Biblioteca", OffsetDateTime.now().plusDays(1)));
        deals.accept(seller, conversation, null, null);
        deals.confirm(buyer, conversation, null);
        deals.confirm(seller, conversation, null);
        reviews.review(buyer, conversation, null, 5, "Puntual y amable");

        var page = new Pagination(100, 0);
        var sold = reputation.history(seller, "selling", page);
        assertThat(sold).hasSize(1);
        assertThat(sold.get(0).get("conversation_id")).isEqualTo(conversation);
        assertThat(sold.get(0).get("counterpart_name")).isEqualTo("Estudiante Sintético");
        assertThat(sold.get(0).get("reviewed")).isEqualTo(false);
        assertThat(reputation.history(seller, "buying", page)).isEmpty();

        var bought = reputation.history(buyer, "buying", page);
        assertThat(bought).hasSize(1);
        assertThat(bought.get(0).get("reviewed")).isEqualTo(true);
        assertThatThrownBy(() -> reputation.history(seller, "all", page)).isInstanceOf(DomainException.class);

        assertThat(reputation.studentProfile(seller, page).get("rating_breakdown"))
            .isEqualTo(Map.of("1", 0L, "2", 0L, "3", 0L, "4", 0L, "5", 1L));
    }
}
