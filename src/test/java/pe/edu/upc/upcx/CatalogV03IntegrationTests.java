package pe.edu.upc.upcx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
class CatalogV03IntegrationTests {
    @Autowired Marketplace market;
    @Autowired AuthService auth;
    @Autowired JdbcClient db;
    @Autowired WebApplicationContext context;
    private final List<UUID> students = new ArrayList<>();

    @AfterEach
    void cleanSyntheticData() {
        for (var id : students) {
            db.sql("DELETE FROM sessions WHERE student_id=?").param(id).update();
            db.sql("DELETE FROM listings WHERE seller_id=?").param(id).update();
            db.sql("DELETE FROM images WHERE owner_id=?").param(id).update();
            db.sql("DELETE FROM students WHERE id=?").param(id).update();
        }
        students.clear();
    }

    UUID student() {
        var id = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name,verified,campus) VALUES (?,?,?,true,'Monterrico')")
            .params(id, "catalogo-" + id + "@upc.edu.pe", "Vendedor Sintético").update();
        students.add(id);
        return id;
    }

    static String token() {
        return "tok" + UUID.randomUUID().toString().substring(0, 8);
    }

    Map<String,Object> publish(UUID seller, String token, String type, String condition, String price) {
        var image = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key) VALUES (?,?,'image/jpeg',?)")
            .params(image, seller, image + ".jpg").update();
        return market.publish(seller, new MarketController.ListingInput("Aviso " + token, "Descripción " + token,
            new BigDecimal(price), "Monterrico", "Libros", condition, image, null, type, false));
    }

    @Test
    @SuppressWarnings("unchecked")
    void metaPublishesTheCatalogVocabulary() {
        var meta = market.meta();
        assertThat((List<String>) meta.get("conditions")).contains("Como nuevo");
        assertThat((List<String>) meta.get("types")).containsExactly("product", "service", "tutoring");
        assertThat((Map<String,Object>) meta.get("suggested_meeting_points")).containsKey("Monterrico");
    }

    @Test
    void conditionsApplyToProductsOnly() {
        var seller = student();
        var token = token();
        assertThatThrownBy(() -> publish(seller, token, "service", "Usado", "10")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> publish(seller, token, "product", null, "10")).isInstanceOf(ResponseStatusException.class);

        var sale = publish(seller, token, "product", "Como nuevo", "20.00");
        assertThat(sale.get("condition")).isEqualTo("Como nuevo");

        var service = publish(seller, token, "service", null, "0");
        assertThat(service.get("type")).isEqualTo("service");
        assertThat(service.get("condition")).isNull();
        assertThat((BigDecimal) service.get("price")).isEqualByComparingTo("0");
    }

    @Test
    void searchMatchesDescriptionAppliesFiltersAndCountsOnlyActiveListings() {
        var seller = student();
        var token = token();
        var used = publish(seller, token, "product", "Usado", "20.00");
        var newer = publish(seller, token, "product", "Como nuevo", "50.00");
        var service = publish(seller, token, "service", null, "0");
        var sold = publish(seller, token, "product", "Nuevo", "30.00");
        db.sql("UPDATE listings SET status='sold' WHERE id=?").param(sold.get("id")).update();

        assertThat(market.search(token, "", "", "", "", null, null, "recent", 100, 0).total()).isEqualTo(3L);
        assertThat(market.search(token, "", "", "Como nuevo", "", null, null, "recent", 100, 0).total()).isEqualTo(1L);
        assertThat(market.search(token, "", "", "", "service", null, null, "recent", 100, 0).total()).isEqualTo(1L);

        var midRange = market.search(token, "", "", "", "", new BigDecimal("10"), new BigDecimal("30"), "recent", 100, 0);
        assertThat(midRange.total()).isEqualTo(1L);
        assertThat(midRange.items().get(0).get("id")).isEqualTo(used.get("id"));

        var cheapestFirst = market.search(token, "", "", "", "", null, null, "price_asc", 100, 0).items();
        assertThat(cheapestFirst.get(0).get("id")).isEqualTo(service.get("id"));
        var priciestFirst = market.search(token, "", "", "", "", null, null, "price_desc", 100, 0).items();
        assertThat(priciestFirst.get(0).get("id")).isEqualTo(newer.get("id"));

        assertThatThrownBy(() -> market.search(token, "", "", "", "", null, null, "bogus", 100, 0)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> market.search(token, "", "", "Dañado", "", null, null, "recent", 100, 0)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void listingsEndpointExposesTheTotalForTheSameFilters() throws Exception {
        var seller = student();
        var token = token();
        publish(seller, token, "product", "Usado", "20.00");
        publish(seller, token, "service", null, "5.00");
        var session = auth.createSession(student());
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/listings").param("q", token).cookie(new Cookie("upcx_session", session)))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Total-Count", "2"));
    }

    @Test
    void profileEditsValidateCampusAndKeepPaymentPhonePrivate() {
        var id = student();
        var own = market.updateProfile(id, new MarketController.ProfileInput("Ana Sintética", "Villa", "Ingeniería", "7", "es", "987654321"));
        assertThat(own.get("payment_phone")).isEqualTo("987654321");
        assertThat(own.get("campus")).isEqualTo("Villa");

        assertThatThrownBy(() -> market.updateProfile(id, new MarketController.ProfileInput("Ana", "Atlántida", null, null, "es", null)))
            .isInstanceOf(ResponseStatusException.class);

        var published = market.studentProfile(id, 100, 0);
        assertThat(published).containsEntry("campus", "Villa").containsEntry("sales_count", 0L);
        assertThat(published).doesNotContainKeys("email", "payment_phone");
    }
}
