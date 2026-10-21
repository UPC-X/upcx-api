package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;

/** US14: a continuous offer stays available while students coordinate and complete deliveries. */
public class ContinuousOfferSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;

    public ContinuousOfferSteps(ScenarioWorld world, CoordinationSteps coordination) {
        this.world = world;
        this.coordination = coordination;
    }

    @When("{word} and {word} complete a delivery of the offer")
    public void completeDelivery(String buyer, String seller) throws Exception {
        coordination.contacted(buyer, seller);
        coordination.acceptedMeeting(buyer, seller);
        coordination.confirmDelivery(buyer);
        coordination.confirmDelivery(seller);
        coordination.detail(buyer);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("completed");
    }

    @Then("the offer is still available in the catalog")
    public void stillAvailable() throws Exception {
        world.call(HttpMethod.GET, "/api/listings/" + coordination.listing(), coordination.seller(), null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.status")).isEqualTo("available");
        assertThat(world.<Object>json("$.reserved_deal_id")).isNull();
    }

    @Then("{word} can agree a meeting for the same offer")
    public void anotherBuyerAgrees(String buyer) throws Exception {
        world.call(HttpMethod.POST, "/api/listings/" + coordination.listing() + "/contact", buyer, null);
        assertThat(world.status()).isEqualTo(200);
        var path = "/api/conversations/" + world.<String>json("$.id") + "/deal";
        world.call(HttpMethod.POST, path, buyer, coordination.termsTomorrow());
        assertThat(world.status()).isEqualTo(200);
        world.call(HttpMethod.POST, path + "/accept", coordination.seller(), Map.of("dealId", world.<String>json("$.deal.id")));
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("agreed");
        assertThat(world.<Boolean>json("$.deal.holds_reservation")).isFalse();
        assertThat(world.<String>json("$.listing_status")).isEqualTo("available");
    }

    @Then("{word} can coordinate another purchase in the same conversation")
    public void sameBuyerAgain(String buyer) throws Exception {
        coordination.proposeTomorrow(buyer);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("proposed");
        assertThat(world.<List<String>>json("$.deal_history[*].status")).containsExactly("proposed", "completed");
    }

    @When("{word} marks the offer as sold")
    public void markSold(String seller) throws Exception {
        world.call(HttpMethod.PUT, "/api/listings/" + coordination.listing() + "/status", seller, Map.of("status", "sold"));
    }

    @Then("the change is refused because a continuous offer stays available")
    public void soldRefused() throws Exception {
        assertThat(world.status()).isEqualTo(409);
        assertThat(world.<String>json("$.code")).isEqualTo("listing.continuous_not_sold");
        assertThat(world.message()).isEqualTo(world.text("listing.continuous_not_sold"));
    }

    @When("{word} turns off the continuous offer")
    public void turnOff(String seller) throws Exception {
        var body = new HashMap<>(coordination.listingBody());
        body.put("continuous", false);
        world.call(HttpMethod.PUT, "/api/listings/" + coordination.listing(), seller, body);
        assertThat(world.status()).isEqualTo(200);
    }

    @Then("the listing is no longer identified as a continuous offer")
    public void notContinuous() throws Exception {
        world.call(HttpMethod.GET, "/api/listings/" + coordination.listing(), coordination.seller(), null);
        assertThat(world.<Boolean>json("$.continuous")).isFalse();
    }

    @Then("the first meeting both students accept reserves it")
    public void firstMeetingReserves() throws Exception {
        var buyer = "Bruno"; // the student of the background who is not the seller
        coordination.contacted(buyer, coordination.seller());
        coordination.acceptedMeeting(buyer, coordination.seller());
        coordination.detail(buyer);
        assertThat(world.<String>json("$.listing_status")).isEqualTo("reserved");
        assertThat(world.<Boolean>json("$.deal.holds_reservation")).isTrue();
    }
}
