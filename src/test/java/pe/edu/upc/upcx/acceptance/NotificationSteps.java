package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpMethod;

/** Notification delivery and message retries through the application's full HTTP security chain. */
public class NotificationSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;
    private String alertId;
    private UUID retryKey;
    private String retryContent;

    public NotificationSteps(ScenarioWorld world, CoordinationSteps coordination) {
        this.world = world;
        this.coordination = coordination;
    }

    @Then("{word} receives an inbox alert {string} from {word}")
    public void receivesAlert(String recipient, String kind, String actor) throws Exception {
        world.call(HttpMethod.GET, "/api/me/notifications?unread=true", recipient, null);
        assertThat(world.status()).isEqualTo(200);
        List<Map<String, Object>> alerts = world.json("$");
        var matching = alerts.stream().filter(alert -> kind.equals(alert.get("kind"))).toList();
        assertThat(matching).hasSize(1);
        var alert = matching.get(0);
        assertThat(alert).containsEntry("actor_id", world.student(actor).id().toString())
            .containsEntry("conversation_id", coordination.conversation().toString())
            .containsEntry("read_at", null);
        alertId = (String) alert.get("id");
    }

    @Then("{word} has no inbox alerts")
    public void noAlerts(String recipient) throws Exception {
        world.call(HttpMethod.GET, "/api/me/notifications", recipient, null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.header("X-Total-Count")).isEqualTo("0");
        assertThat(world.<List<Object>>json("$")).isEmpty();
    }

    @When("{word} marks that inbox alert as read")
    public void readsAlert(String recipient) throws Exception {
        world.call(HttpMethod.POST, "/api/me/notifications/read", recipient, Map.of("ids", List.of(alertId)));
        assertThat(world.status()).isEqualTo(200);
    }

    @Then("that inbox alert is no longer in {word}'s unread results")
    public void alertNoLongerUnread(String recipient) throws Exception {
        world.call(HttpMethod.GET, "/api/me/notifications?unread=true", recipient, null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<List<String>>json("$[*].id")).doesNotContain(alertId);
        world.call(HttpMethod.GET, "/api/me/notifications", recipient, null);
        List<Map<String, Object>> all = world.json("$");
        assertThat(all.stream().filter(alert -> alertId.equals(alert.get("id"))).findFirst().orElseThrow().get("read_at")).isNotNull();
    }

    @When("{word} sends {string} using a retry key")
    public void sendsWithRetryKey(String actor, String content) throws Exception {
        retryKey = UUID.randomUUID();
        retryContent = content;
        retriesMessage(actor);
    }

    @When("{word} retries that same chat message")
    public void retriesMessage(String actor) throws Exception {
        world.call(HttpMethod.POST, "/api/conversations/" + coordination.conversation() + "/messages", actor,
            Map.of("content", retryContent, "clientId", retryKey.toString()));
        assertThat(world.status()).isEqualTo(200);
    }

    @Then("{word} has {int} unread chat message(s) in {int} conversation(s)")
    public void hasUnreadChatCounts(String recipient, int messages, int conversations) throws Exception {
        world.call(HttpMethod.GET, "/api/me/summary", recipient, null);
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.<Integer>json("$.unread_messages")).isEqualTo(messages);
        assertThat(world.<Integer>json("$.unread_conversations")).isEqualTo(conversations);
    }

    @Then("the conversation contains one copy of the retried message")
    public void oneRetriedMessage() throws Exception {
        world.call(HttpMethod.GET, "/api/conversations/" + coordination.conversation() + "/messages", coordination.seller(), null);
        List<Map<String, Object>> messages = world.json("$");
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0)).containsEntry("client_id", retryKey.toString()).containsEntry("content", retryContent);
    }

    @When("{word} marks the current conversation as read")
    public void readsConversation(String recipient) throws Exception {
        world.call(HttpMethod.POST, "/api/conversations/" + coordination.conversation() + "/read", recipient, null);
        assertThat(world.status()).isEqualTo(200);
    }
}
