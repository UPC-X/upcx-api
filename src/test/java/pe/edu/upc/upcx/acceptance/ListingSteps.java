package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;

/** US07: a seller publishes a listing and the campus finds it in the catalog. */
public class ListingSteps {
    private final ScenarioWorld world;
    private final String token = "bdd" + UUID.randomUUID().toString().substring(0, 8);
    private final Map<String, Object> draft = new HashMap<>();
    private UUID listing;

    public ListingSteps(ScenarioWorld world) {
        this.world = world;
    }

    @Given("{word} is a verified student")
    public void verifiedStudent(String name) {
        world.student(name);
    }

    @Given("{word} fills in every required field of a listing")
    public void completeDraft(String seller) {
        draft.putAll(Map.of("title", "Apuntes de Cálculo " + token, "description", "Apuntes sintéticos " + token,
            "price", new BigDecimal("35.00"), "campus", "Monterrico", "category", "Libros", "condition", "Usado",
            "type", "product", "imageId", world.photo(seller).toString()));
    }

    @Given("{word} fills in a listing but leaves out the {word}")
    public void incompleteDraft(String seller, String field) {
        completeDraft(seller);
        assertThat(draft.remove(field)).isNotNull();
    }

    @When("{word} confirms the publication")
    public void publish(String seller) throws Exception {
        world.call(HttpMethod.POST, "/api/listings", seller, draft);
        if (world.status() == 200) {
            listing = UUID.fromString(world.json("$.id"));
            world.published(listing);
        }
    }

    @Then("the listing is saved")
    public void saved() throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.title")).isEqualTo(draft.get("title"));
        assertThat(world.<String>json("$.status")).isEqualTo("available");
    }

    @Then("{word} finds it in the catalog")
    public void foundInCatalog(String student) throws Exception {
        searchCatalog(student);
        assertThat(world.header("X-Total-Count")).isEqualTo("1");
        assertThat(world.<List<String>>json("$[*].id")).containsExactly(listing.toString());
    }

    @Then("the publication is stopped with a request to review the required fields")
    public void stopped() throws Exception {
        assertThat(world.status()).isEqualTo(400);
        assertThat(world.message()).isEqualTo(world.text("request.invalid_fields"));
    }

    @Then("{word} does not find it in the catalog")
    public void notInCatalog(String student) throws Exception {
        searchCatalog(student);
        assertThat(world.header("X-Total-Count")).isEqualTo("0");
    }

    private void searchCatalog(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/listings?q=" + token, student, null);
        assertThat(world.status()).isEqualTo(200);
    }
}
