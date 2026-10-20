package pe.edu.upc.upcx;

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
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
class MarketV03bIntegrationTests {
    @Autowired Marketplace market;
    @Autowired JdbcClient db;
    private final List<UUID> students = new ArrayList<>();
    private final List<UUID> listings = new ArrayList<>();

    @AfterEach
    void cleanSyntheticData() {
        for (var listing : listings) {
            db.sql("UPDATE listings SET reserved_deal_id=NULL WHERE id=?").param(listing).update();
            db.sql("DELETE FROM reviews WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)").param(listing).update();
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

    static MarketController.ListingInput input(String token, List<UUID> photos) {
        return new MarketController.ListingInput("Aviso " + token, "Descripción " + token, new BigDecimal("30.00"),
            "Monterrico", "Libros", "Usado", null, photos, "product", false);
    }

    UUID publish(UUID seller, String token, List<UUID> photos) {
        var listing = (UUID) market.publish(seller, input(token, photos)).get("id");
        listings.add(listing);
        return listing;
    }

    long unread(UUID user, UUID conversation) {
        return market.conversations(user).stream().filter(c -> conversation.equals(c.get("id")))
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

        assertThat(market.listing(seller, listing).get("image_id")).isEqualTo(first);
        assertThat((List<UUID>) market.listing(seller, listing).get("image_ids")).containsExactly(first, second);

        var updated = market.updateListing(seller, listing, input(token, List.of(second, first)));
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

        assertThatThrownBy(() -> publish(seller, token, photos)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> publish(seller, token, List.of(photos.get(0), photos.get(0)))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> publish(seller, token, List.of(photo(other)))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> market.publish(seller, new MarketController.ListingInput("Aviso " + token, "Descripción",
            new BigDecimal("30.00"), "Monterrico", "Libros", "Usado", photos.get(1), List.of(photos.get(0)), "product", false)))
            .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void pausedListingsLeaveTheCatalogAndCannotStartConversations() {
        var seller = student();
        var buyer = student();
        var token = token();
        var listing = publish(seller, token, List.of(photo(seller)));

        market.changeStatus(seller, listing, "paused");
        assertThat(market.search(token, "", "", "", "", null, null, "recent", 20, 0).items()).isEmpty();
        assertThat(market.listing(seller, listing).get("status")).isEqualTo("paused");
        assertThatThrownBy(() -> market.contact(buyer, listing)).isInstanceOf(ResponseStatusException.class);

        market.changeStatus(seller, listing, "available");
        assertThat(market.search(token, "", "", "", "", null, null, "recent", 20, 0).items()).hasSize(1);
    }

    @Test
    void sellersCannotReopenSoldListingsOrSetReservationsByHand() {
        var seller = student();
        var listing = publish(seller, token(), List.of(photo(seller)));

        market.changeStatus(seller, listing, "sold");
        assertThat(market.listing(seller, listing).get("status")).isEqualTo("sold");
        assertThatThrownBy(() -> market.changeStatus(seller, listing, "available")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> market.changeStatus(seller, listing, "reserved")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void unreadCountsOnlyTheCounterpartMessagesAfterTheLastRead() {
        var seller = student();
        var buyer = student();
        var listing = publish(seller, token(), List.of(photo(seller)));
        var conversation = (UUID) market.contact(buyer, listing).get("id");

        market.message(buyer, conversation, "Hola, ¿sigue disponible?");
        market.message(buyer, conversation, "¿Podemos vernos mañana?");
        assertThat(unread(seller, conversation)).isEqualTo(2L);
        assertThat(unread(buyer, conversation)).isZero();
        assertThat(market.conversations(seller).get(0).get("last_message")).isEqualTo("¿Podemos vernos mañana?");

        market.markRead(seller, conversation);
        assertThat(unread(seller, conversation)).isZero();

        market.message(buyer, conversation, "¿A qué hora?");
        assertThat(unread(seller, conversation)).isEqualTo(1L);
        market.message(seller, conversation, "A las 2 pm.");
        assertThat(unread(buyer, conversation)).isEqualTo(1L);
        // Replying does not mark the thread as read; the client calls /read when it shows the messages.
        assertThat(unread(seller, conversation)).isEqualTo(1L);
        market.markRead(seller, conversation);
        assertThat(unread(seller, conversation)).isZero();
    }

    @Test
    void completedDealsShowInEachHistoryAndFeedTheRatingBreakdown() {
        var seller = student();
        var buyer = student();
        var listing = publish(seller, token(), List.of(photo(seller)));
        var conversation = (UUID) market.contact(buyer, listing).get("id");
        market.propose(buyer, conversation, new MarketController.DealInput(new BigDecimal("30.00"), "Monterrico",
            "Biblioteca", OffsetDateTime.now().plusDays(1)));
        market.transition(seller, conversation, "accept");
        market.transition(buyer, conversation, "confirm");
        market.transition(seller, conversation, "confirm");
        market.review(buyer, conversation, 5, "Puntual y amable");

        var sold = market.history(seller, "selling", 100, 0);
        assertThat(sold).hasSize(1);
        assertThat(sold.get(0).get("conversation_id")).isEqualTo(conversation);
        assertThat(sold.get(0).get("counterpart_name")).isEqualTo("Estudiante Sintético");
        assertThat(sold.get(0).get("reviewed")).isEqualTo(false);
        assertThat(market.history(seller, "buying", 100, 0)).isEmpty();

        var bought = market.history(buyer, "buying", 100, 0);
        assertThat(bought).hasSize(1);
        assertThat(bought.get(0).get("reviewed")).isEqualTo(true);
        assertThatThrownBy(() -> market.history(seller, "all", 100, 0)).isInstanceOf(ResponseStatusException.class);

        assertThat(market.studentProfile(seller, 100, 0).get("rating_breakdown"))
            .isEqualTo(Map.of("1", 0L, "2", 0L, "3", 0L, "4", 0L, "5", 1L));
    }
}
