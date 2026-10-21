package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;

/** US01 and US02: registration with the institutional mailbox and its one-time code. */
public class AccessSteps {
    private static final String PASSWORD = "Synthetic-bdd-password-2026!";
    private final ScenarioWorld world;
    private final OtpMailer mail;
    private final JdbcClient db;
    private final Map<UUID, String> inbox = new ConcurrentHashMap<>();
    private String email;
    private UUID challenge;
    private String code;

    public AccessSteps(ScenarioWorld world, OtpMailer mail, JdbcClient db) {
        this.world = world;
        this.mail = mail;
        this.db = db;
    }

    @Before("@US01 or @US02")
    public void deliverCodesToASyntheticInbox() {
        doAnswer(call -> {
            inbox.put(call.getArgument(0), call.getArgument(3));
            return null;
        }).when(mail).send(any(UUID.class), anyString(), anyString(), anyString());
    }

    @Given("a student enters an email ending in {string}")
    public void institutionalEmail(String domain) {
        email = "bdd-" + UUID.randomUUID() + domain;
    }

    @Given("a student enters the email {string}")
    public void email(String address) {
        email = address;
    }

    @When("they request the registration")
    public void register() throws Exception {
        world.registered(email);
        world.call(HttpMethod.POST, "/api/auth/register", null,
            Map.of("email", email, "name", "Estudiante (dato sintético)", "password", PASSWORD));
        if (world.status() == 200) challenge = UUID.fromString(world.json("$.challengeId"));
    }

    @Then("the system validates the domain and emails an activation code to that mailbox")
    public void activationCodeSent() {
        assertThat(world.status()).isEqualTo(200);
        verify(mail).send(eq(challenge), eq(email), eq("verify"), matches("[0-9]{6}"));
        assertThat(verified()).isFalse();
    }

    @Then("the registration is refused because only @upc.edu.pe accounts are allowed")
    public void refusedDomain() throws Exception {
        assertThat(world.status()).isEqualTo(400);
        assertThat(world.message()).isEqualTo(world.text("auth.email_not_institutional"));
    }

    @Then("no activation code is sent")
    public void noCodeSent() {
        assertThat(inbox).isEmpty();
        assertThat(db.sql("SELECT count(*) FROM students WHERE email=?").param(email).query(Long.class).single()).isZero();
    }

    @Given("a registered student received the activation code")
    public void registeredStudent() throws Exception {
        institutionalEmail("@upc.edu.pe");
        register();
        assertThat(world.status()).isEqualTo(200);
        code = inbox.get(challenge);
        assertThat(code).matches("[0-9]{6}");
    }

    @Given("the code does not match the one issued")
    public void wrongCode() {
        code = String.format("%06d", (Integer.parseInt(code) + 1) % 1_000_000);
    }

    @Given("the code has already expired")
    public void expiredCode() {
        db.sql("UPDATE challenges SET expires_at = now() - interval '1 second' WHERE id=?").param(challenge).update();
    }

    @When("they enter the exact code before it expires")
    public void enterCode() throws Exception {
        submitVerification();
    }

    @When("they submit the verification")
    public void submitVerification() throws Exception {
        world.call(HttpMethod.POST, "/api/auth/verify", null, Map.of("challengeId", challenge.toString(), "code", code));
    }

    @Then("the account is activated and the verification is confirmed")
    public void activated() throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(world.message()).isEqualTo(world.text("auth.email_verified"));
        assertThat(verified()).isTrue();
    }

    @Then("access is denied")
    public void denied() throws Exception {
        assertThat(world.status()).isEqualTo(400);
        assertThat(world.message()).isIn(world.text("auth.code_invalid"), world.text("auth.code_expired"));
        assertThat(verified()).isFalse();
    }

    @Then("once a minute has passed they can request a new code that activates the account")
    public void resendAndActivate() throws Exception {
        // The API sends one code per minute; move the first one back instead of waiting.
        db.sql("UPDATE challenges SET created_at = created_at - interval '1 minute' WHERE id=?").param(challenge).update();
        world.call(HttpMethod.POST, "/api/auth/resend", null, Map.of("email", email, "challengeId", challenge.toString()));
        assertThat(world.status()).isEqualTo(200);
        challenge = UUID.fromString(world.json("$.challengeId"));
        code = inbox.get(challenge);
        submitVerification();
        activated();
    }

    private boolean verified() {
        return db.sql("SELECT verified FROM students WHERE email=?").param(email).query(Boolean.class).single();
    }
}
