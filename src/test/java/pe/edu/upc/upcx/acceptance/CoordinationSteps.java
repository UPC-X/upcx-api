package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpMethod;

/**
 * US33, US34 and US38: buyer and seller agree where and when to meet, then both confirm the delivery. Holds the
 * listing and conversation the other transaction steps act on. Every step names the deal and the revision the
 * student's screen shows, as current clients do.
 */
public class CoordinationSteps {
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final BigDecimal PRICE = new BigDecimal("40.00");
    private final ScenarioWorld world;
    private final Set<String> confirmed = new HashSet<>();
    private String seller, buyer, campus, point;
    private UUID listing, conversation;
    private OffsetDateTime meetingAt;
    private Map<String, Object> listingBody;

    public CoordinationSteps(ScenarioWorld world) {
        this.world = world;
    }

    @Given("{word} published a listing delivered at the {string} campus")
    public void published(String seller, String campus) throws Exception {
        publish(seller, campus, Map.of("title", "Calculadora científica (dato sintético)", "description", "Aviso sintético para coordinar la entrega",
            "price", PRICE, "campus", campus, "category", "Tecnología", "condition", "Usado", "imageId", world.photo(seller).toString()));
    }

    @Given("{word} published a continuous offer delivered at the {string} campus")
    public void publishedContinuous(String seller, String campus) throws Exception {
        publish(seller, campus, Map.of("title", "Tutoría de Cálculo (dato sintético)", "description", "Oferta continua sintética",
            "price", PRICE, "campus", campus, "category", "Otros", "type", "tutoring", "continuous", true, "imageId", world.photo(seller).toString()));
    }

    @Given("{word} contacted {word} about the listing")
    public void contacted(String buyer, String seller) throws Exception {
        assertThat(seller).isEqualTo(this.seller);
        this.buyer = buyer;
        world.call(HttpMethod.POST, "/api/listings/" + listing + "/contact", buyer, null);
        assertThat(world.status()).isEqualTo(200);
        conversation = UUID.fromString(world.json("$.id"));
    }

    @When("{word} proposes to meet at a suggested point of the {string} campus")
    public void proposeSuggestedPoint(String student, String campus) throws Exception {
        world.call(HttpMethod.GET, "/api/meta", student, null);
        List<String> points = world.json("$.suggested_meeting_points['" + campus + "']");
        point = points.get(0);
        propose(student, campus, point, tomorrowAt(14, 30));
    }

    @When("{word} proposes to meet at the {string} campus")
    public void proposeAtCampus(String student, String campus) throws Exception {
        propose(student, campus, "Biblioteca", tomorrowAt(14, 30));
    }

    @Then("the conversation records that point as the official delivery place")
    public void pointRecorded() throws Exception {
        assertThat(world.status()).isEqualTo(200);
        detail(seller);
        assertThat(world.<String>json("$.deal.meeting_point")).isEqualTo(point);
        assertThat(world.<String>json("$.deal.campus")).isEqualTo(campus);
    }

    @Then("the proposal is refused because the meeting must be at the listing's campus")
    public void campusMismatch() throws Exception {
        assertThat(world.status()).isEqualTo(400);
        assertThat(world.message()).isEqualTo(world.text("deal.campus_mismatch"));
    }

    @Then("the conversation still has no deal")
    public void noDeal() throws Exception {
        detail(buyer);
        assertThat(world.<Object>json("$.deal")).isNull();
    }

    @Given("{word} proposed to meet tomorrow at {int}:{int}")
    public void proposedTomorrow(String student, int hour, int minute) throws Exception {
        propose(student, campus, "Biblioteca", tomorrowAt(hour, minute));
        assertThat(world.status()).isEqualTo(200);
    }

    @When("{word} accepts the proposal")
    public void accept(String student) throws Exception {
        var shown = shownDeal(student);
        world.call(HttpMethod.POST, dealPath() + "/accept", student, Map.of("dealId", shown.get("dealId"), "revision", shown.get("revision")));
    }

    @Then("the deal records the agreed date and time")
    public void agreedTime() throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("agreed");
        assertThat(OffsetDateTime.parse(world.json("$.deal.meeting_at")).toInstant()).isEqualTo(meetingAt.toInstant());
    }

    @Then("the listing is reserved for the deal")
    public void reserved() throws Exception {
        detail(buyer);
        assertThat(world.<String>json("$.listing_status")).isEqualTo("reserved");
    }

    @Given("{word} and {word} accepted a meeting")
    public void acceptedMeeting(String proposer, String counterpart) throws Exception {
        proposedTomorrow(proposer, 14, 30);
        accept(counterpart);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("agreed");
    }

    @When("{word} moves the meeting to another time")
    public void reschedule(String student) throws Exception {
        meetingAt = meetingAt.plusDays(1);
        var revision = new HashMap<>(terms(campus, "Biblioteca", meetingAt));
        revision.put("dealId", shownDeal(student).get("dealId"));
        world.call(HttpMethod.PUT, dealPath(), student, revision);
    }

    @Then("the previous acceptance is invalidated")
    public void acceptanceInvalidated() throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("proposed");
        assertThat(world.<String>json("$.listing_status")).isEqualTo("available");
    }

    @Then("{word} is asked to accept the new proposal")
    public void counterpartAsked(String counterpart) throws Exception {
        var buyerAsked = counterpart.equals(buyer);
        assertThat(world.<Boolean>json("$.deal.buyer_accepted")).isEqualTo(!buyerAsked);
        assertThat(world.<Boolean>json("$.deal.seller_accepted")).isEqualTo(buyerAsked);
    }

    @When("{word} confirms the delivery")
    public void confirmDelivery(String student) throws Exception {
        world.call(HttpMethod.POST, dealPath() + "/confirm", student, Map.of("dealId", shownDeal(student).get("dealId")));
        assertThat(world.status()).isEqualTo(200);
        confirmed.add(student);
    }

    @Then("the deal is {string}")
    public void dealStatus(String status) throws Exception {
        detail(buyer);
        assertThat(world.<String>json("$.deal.status")).isEqualTo(status);
    }

    @Then("the listing is sold")
    public void sold() throws Exception {
        detail(seller);
        assertThat(world.<String>json("$.listing_status")).isEqualTo("sold");
    }

    @Then("both students can rate each other")
    public void bothRate() throws Exception {
        for (var author : List.of(buyer, seller)) {
            review(author);
            assertThat(world.status()).isEqualTo(200);
        }
        assertThat(world.<List<?>>json("$.reviews")).hasSize(2);
    }

    @Then("the deal stays pending")
    public void pending() throws Exception {
        detail(seller);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("agreed");
        assertThat(world.<Boolean>json("$.deal.buyer_confirmed")).isEqualTo(confirmed.contains(buyer));
        assertThat(world.<Boolean>json("$.deal.seller_confirmed")).isEqualTo(confirmed.contains(seller));
    }

    @Then("neither student can rate the other yet")
    public void nobodyRates() throws Exception {
        for (var author : List.of(buyer, seller)) {
            review(author);
            assertThat(world.status()).isEqualTo(409);
            assertThat(world.message()).isEqualTo(world.text("review.not_completed"));
        }
    }

    /** The deal the student's conversation shows now, as a client would name it in its next step. */
    Map<String, Object> shownDeal(String student) throws Exception {
        detail(student);
        return Map.of("dealId", world.<String>json("$.deal.id"), "revision", world.<Integer>json("$.deal.revision"));
    }

    void detail(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/conversations/" + conversation, student, null);
        assertThat(world.status()).isEqualTo(200);
    }

    void proposeTomorrow(String student) throws Exception {
        propose(student, campus, "Biblioteca", tomorrowAt(14, 30));
    }

    Map<String, Object> termsTomorrow() { return terms(campus, "Biblioteca", tomorrowAt(14, 30)); }

    String seller() { return seller; }
    String buyer() { return buyer; }
    UUID listing() { return listing; }
    UUID conversation() { return conversation; }
    String dealPath() { return "/api/conversations/" + conversation + "/deal"; }
    Map<String, Object> listingBody() { return listingBody; }

    private void publish(String seller, String campus, Map<String, Object> body) throws Exception {
        this.seller = seller;
        this.campus = campus;
        world.call(HttpMethod.POST, "/api/listings", seller, body);
        assertThat(world.status()).isEqualTo(200);
        listing = UUID.fromString(world.json("$.id"));
        listingBody = body;
        world.published(listing);
    }

    private void propose(String student, String campus, String point, OffsetDateTime at) throws Exception {
        meetingAt = at;
        world.call(HttpMethod.POST, dealPath(), student, terms(campus, point, at));
    }

    private void review(String author) throws Exception {
        world.call(HttpMethod.POST, "/api/conversations/" + conversation + "/reviews", author,
            Map.of("rating", 5, "comment", "Entrega puntual (reseña sintética)"));
    }

    private static Map<String, Object> terms(String campus, String point, OffsetDateTime at) {
        return Map.of("price", PRICE, "campus", campus, "meetingPoint", point, "meetingAt", at.toString());
    }

    private static OffsetDateTime tomorrowAt(int hour, int minute) {
        return ZonedDateTime.now(LIMA).plusDays(1).withHour(hour).withMinute(minute).truncatedTo(ChronoUnit.MINUTES).toOffsetDateTime();
    }
}
