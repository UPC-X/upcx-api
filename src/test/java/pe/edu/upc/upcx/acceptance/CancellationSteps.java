package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;

/** US35 and US39: a meeting that falls through stays in the conversation, which takes new proposals up to a limit. */
public class CancellationSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;
    private String cancelledDeal;

    public CancellationSteps(ScenarioWorld world, CoordinationSteps coordination) {
        this.world = world;
        this.coordination = coordination;
    }

    @When("{word} cancels the meeting because {string}")
    public void cancelBecause(String student, String reason) throws Exception {
        cancel(student, reason);
    }

    @When("{word} cancels the meeting")
    public void cancelWithoutReason(String student) throws Exception {
        cancel(student, null);
    }

    @Given("{word} cancelled the meeting")
    public void cancelled(String student) throws Exception {
        cancel(student, null);
        assertThat(world.status()).isEqualTo(200);
    }

    @Given("{int} meetings of the conversation were cancelled")
    public void meetingsCancelled(int count) throws Exception {
        for (int meeting = 0; meeting < count; meeting++) {
            // The background agreed the first meeting; each later one is proposed again before it falls through.
            if (meeting > 0) {
                coordination.proposeTomorrow(coordination.buyer());
                assertThat(world.status()).isEqualTo(200);
            }
            cancelled(coordination.seller());
        }
    }

    @Given("both students confirmed the delivery")
    public void bothConfirmed() throws Exception {
        coordination.confirmDelivery(coordination.buyer());
        coordination.confirmDelivery(coordination.seller());
    }

    @When("{word} proposes a new meeting")
    public void proposeAgain(String student) throws Exception {
        coordination.proposeTomorrow(student);
    }

    @Then("the conversation shows that {word} cancelled because {string}")
    public void cancellationShown(String student, String reason) throws Exception {
        coordination.detail(coordination.buyer());
        List<Map<String, Object>> steps = world.json("$.deal.events");
        var last = steps.get(steps.size() - 1);
        assertThat(last).containsEntry("type", "cancelled").containsEntry("reason", reason)
            .containsEntry("actor_id", world.student(student).id().toString());
    }

    @Then("the listing is available again")
    public void availableAgain() throws Exception {
        coordination.detail(coordination.seller());
        assertThat(world.<String>json("$.listing_status")).isEqualTo("available");
        assertThat(world.<Boolean>json("$.deal.holds_reservation")).isFalse();
    }

    @Then("the cancellation is refused because the delivery was already completed")
    public void refusedAfterCompletion() throws Exception {
        assertThat(world.status()).isEqualTo(409);
        assertThat(world.message()).isEqualTo(world.text("deal.completed"));
        assertThat(world.<String>json("$.code")).isEqualTo("deal.completed");
    }

    @Then("the conversation has a new proposal waiting for {word}")
    public void newProposal(String counterpart) throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<String>json("$.deal.status")).isEqualTo("proposed");
        assertThat(world.<String>json("$.deal.id")).isNotEqualTo(cancelledDeal);
        var waitingOnSeller = counterpart.equals(coordination.seller());
        assertThat(world.<Boolean>json(waitingOnSeller ? "$.deal.seller_accepted" : "$.deal.buyer_accepted")).isFalse();
    }

    @Then("the cancelled meeting stays in the conversation history")
    public void cancelledInHistory() throws Exception {
        assertThat(world.<List<String>>json("$.deal_history[*].id")).hasSize(2).last().isEqualTo(cancelledDeal);
        assertThat(world.<String>json("$.deal_history[1].status")).isEqualTo("cancelled");
    }

    @Then("the proposal is refused because the conversation reached its limit")
    public void limitReached() throws Exception {
        assertThat(world.status()).isEqualTo(409);
        assertThat(world.<String>json("$.code")).isEqualTo("deal.attempts_exhausted");
        assertThat(world.message()).isEqualTo(world.text("deal.attempts_exhausted"));
    }

    private void cancel(String student, String reason) throws Exception {
        cancelledDeal = (String) coordination.shownDeal(student).get("dealId");
        var body = new HashMap<String, Object>(Map.of("dealId", cancelledDeal));
        if (reason != null) body.put("reason", reason);
        world.call(HttpMethod.POST, coordination.dealPath() + "/cancel", student, body);
    }
}
