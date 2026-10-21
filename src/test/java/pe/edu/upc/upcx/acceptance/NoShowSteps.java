package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

/** US39: a student who waited at the meeting point records that the other did not come. */
public class NoShowSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;
    private final JdbcClient db;

    public NoShowSteps(ScenarioWorld world, CoordinationSteps coordination, JdbcClient db) {
        this.world = world;
        this.coordination = coordination;
        this.db = db;
    }

    // Students cannot set a meeting in the past, so the scenario moves the agreed one back in the synthetic data.
    @Given("the waiting time after the meeting is over")
    public void waitingTimeOver() throws Exception {
        var deal = UUID.fromString((String) coordination.shownDeal(coordination.buyer()).get("dealId"));
        db.sql("UPDATE deals SET meeting_at=now()-interval '16 minutes' WHERE id=?").param(deal).update();
    }

    @When("{word} reports that {word} did not show up")
    public void reportNoShow(String reporter, String absent) throws Exception {
        assertThat(absent).isIn(coordination.buyer(), coordination.seller()).isNotEqualTo(reporter);
        var deal = coordination.shownDeal(reporter).get("dealId");
        world.call(HttpMethod.POST, coordination.dealPath() + "/no-show", reporter, Map.of("dealId", deal));
    }

    @Then("the report is refused until the waiting time is over")
    public void tooEarly() throws Exception {
        assertThat(world.status()).isEqualTo(409);
        assertThat(world.<String>json("$.code")).isEqualTo("deal.no_show_too_early");
        assertThat(world.message()).isEqualTo(world.text("deal.no_show_too_early"));
    }

    @Then("{word}'s public profile shows {int} no-show declaration(s)")
    public void declarations(String student, int count) throws Exception {
        world.call(HttpMethod.GET, "/api/students/" + world.student(student).id(), coordination.buyer(), null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<Integer>json("$.no_show_declarations")).isEqualTo(count);
    }
}
