package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;

/** US28 and US50, through real HTTP and participant authorization. */
public class SupportSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;
    private String ticket;

    public SupportSteps(ScenarioWorld world, CoordinationSteps coordination) {
        this.world = world;
        this.coordination = coordination;
    }

    @When("{word} reports the listing because {string} with detail {string}")
    public void reports(String student, String reason, String detail) throws Exception {
        world.call(HttpMethod.POST, "/api/listings/" + coordination.listing() + "/reports", student, Map.of("reason", reason, "detail", detail));
    }

    @Given("{word} reported the listing because {string}")
    public void reported(String student, String reason) throws Exception {
        reports(student, reason, "Reporte sintético");
        assertThat(world.status()).isEqualTo(200);
    }

    @When("{word} reports the listing without a reason")
    public void reportsWithoutReason(String student) throws Exception {
        world.call(HttpMethod.POST, "/api/listings/" + coordination.listing() + "/reports", student, Map.of());
    }

    @Then("the report is received with status {string}")
    public void reportReceived(String status) throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.id")).isNotBlank();
        assertThat(world.<String>json("$.listing_id")).isEqualTo(coordination.listing().toString());
        assertThat(world.<String>json("$.status")).isEqualTo(status);
    }

    @Then("{word} sees the listing is under review")
    public void seesReviewFlag(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/listings/" + coordination.listing(), student, null);
        assertThat(world.<Boolean>json("$.under_review")).isTrue();
        assertThat(world.<String>json("$.status")).isEqualTo("available");
    }

    @Then("{word} cannot see the listing review flag")
    public void cannotSeeReviewFlag(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/listings/" + coordination.listing(), student, null);
        assertThat(world.<Map<String,Object>>json("$")).doesNotContainKey("under_review");
    }

    @Then("support rejects the request with status {int}")
    public void rejected(int status) { assertThat(world.status()).isEqualTo(status); }

    @Then("the support error code is {string}")
    public void errorCode(String code) throws Exception { assertThat(world.<String>json("$.code")).isEqualTo(code); }

    @When("{word} contacts support about {string} saying {string}")
    public void contactsSupport(String student, String subject, String body) throws Exception {
        world.call(HttpMethod.POST, "/api/support", student, Map.of("subject", subject, "body", body));
    }

    @When("a visitor contacts support from {string} about {string} saying {string}")
    public void guestSupport(String email, String subject, String body) throws Exception {
        world.call(HttpMethod.POST, "/api/support/guest", null, Map.of("email", email, "subject", subject, "body", body));
    }

    @Then("the visitor support ticket is received with status {string}")
    public void guestReceived(String status) throws Exception {
        assertThat(world.status()).isEqualTo(201);
        ticket = world.json("$.id");
        world.guestTicket(ticket);
        assertThat(world.<String>json("$.status")).isEqualTo(status);
        assertThat(world.<Map<String,Object>>json("$")).containsOnlyKeys("id", "status");
    }

    @Then("the support ticket is received with status {string}")
    public void ticketReceived(String status) throws Exception {
        assertThat(world.status()).isEqualTo(200);
        ticket = world.json("$.id");
        assertThat(ticket).isNotBlank();
        assertThat(world.<String>json("$.status")).isEqualTo(status);
    }

    @Then("{word} can find that ticket in their support requests")
    public void findsTicket(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/me/support", student, null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<List<String>>json("$[*].id")).contains(ticket);
    }

    @Then("{word} cannot find that ticket in their support requests")
    public void cannotFindTicket(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/me/support", student, null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<List<String>>json("$[*].id")).doesNotContain(ticket);
    }
}
