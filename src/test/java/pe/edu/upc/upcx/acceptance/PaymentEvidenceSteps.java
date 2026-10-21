package pe.edu.upc.upcx.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import pe.edu.upc.upcx.testing.SyntheticImages;

/** US36 and US37: the payer attaches the receipt and the receiver declares whether the money arrived. */
public class PaymentEvidenceSteps {
    private final ScenarioWorld world;
    private final CoordinationSteps coordination;
    private String receipt;

    public PaymentEvidenceSteps(ScenarioWorld world, CoordinationSteps coordination) {
        this.world = world;
        this.coordination = coordination;
    }

    @When("{word} attaches the receipt of a {string} payment of {bigdecimal} ending in {string}")
    public void attachWithDetails(String payer, String method, BigDecimal amount, String reference) throws Exception {
        attach(payer, png(), Map.of("method", method, "amount", amount.toPlainString(), "reference", reference));
    }

    @Given("{word} attached the receipt of the payment")
    public void attached(String payer) throws Exception {
        attach(payer, png(), Map.of("method", "plin", "amount", "40.00"));
        assertThat(world.status()).isEqualTo(200);
        receipt = world.json("$.id");
    }

    @When("{word} attaches a PDF file as the receipt")
    public void attachPdf(String payer) throws Exception {
        attach(payer, new MockMultipartFile("file", "comprobante.pdf", "application/pdf",
            "%PDF-1.4 comprobante sintético".getBytes(StandardCharsets.UTF_8)), Map.of());
    }

    @When("{word} attaches a corrected receipt")
    public void attachCorrection(String payer) throws Exception {
        attach(payer, png(), Map.of("method", "plin", "amount", "40.00", "replacesId", receipt));
        assertThat(world.status()).isEqualTo(200);
    }

    @When("{word} declares the payment received")
    public void declareReceived(String student) throws Exception {
        world.call(HttpMethod.POST, "/api/payment-evidences/" + receipt + "/received", student, null);
    }

    @When("{word} reports a discrepancy because {string}")
    public void dispute(String student, String note) throws Exception {
        world.call(HttpMethod.POST, "/api/payment-evidences/" + receipt + "/disputed", student, Map.of("note", note));
    }

    @Given("{word} reported a discrepancy")
    public void disputed(String student) throws Exception {
        world.call(HttpMethod.POST, "/api/payment-evidences/" + receipt + "/disputed", student, null);
        assertThat(world.status()).isEqualTo(200);
    }

    @Then("the conversation keeps the receipt as {string} with its method, amount and reference")
    public void keptWithDetails(String status) throws Exception {
        assertThat(world.status()).isEqualTo(200);
        var stored = receipts(coordination.buyer());
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0)).containsEntry("status", status).containsEntry("method", "yape").containsEntry("reference", "4821");
        assertThat(new BigDecimal(stored.get(0).get("amount").toString())).isEqualByComparingTo("40.00");
    }

    @Then("only {word} and {word} can see the receipt")
    public void onlyParticipantsSee(String first, String second) throws Exception {
        var image = "/api/payment-evidences/" + receipts(first).get(0).get("id") + "/image";
        for (var participant : List.of(first, second)) {
            world.call(HttpMethod.GET, image, participant, null);
            assertThat(world.status()).isEqualTo(200);
        }
        world.call(HttpMethod.GET, image, "Intrusa", null);
        assertThat(world.status()).isEqualTo(403);
    }

    @Then("the receipt is refused with the allowed formats")
    public void refusedFormat() throws Exception {
        assertThat(world.status()).isEqualTo(400);
        assertThat(world.<String>json("$.code")).isEqualTo("image.format_invalid");
        assertThat(world.message()).isEqualTo(world.text("image.format_invalid"));
    }

    @Then("the conversation has no receipts")
    public void noReceipts() throws Exception {
        assertThat(receipts(coordination.buyer())).isEmpty();
    }

    @Then("the receipt is {string} by {word}")
    public void reviewedBy(String status, String reviewer) throws Exception {
        assertThat(world.status()).isEqualTo(200);
        assertThat(receipts(coordination.buyer()).get(0)).containsEntry("status", status)
            .containsEntry("reviewed_by", world.student(reviewer).id().toString());
    }

    @Then("the receipt is {string} by {word} with the note {string}")
    public void reviewedWithNote(String status, String reviewer, String note) throws Exception {
        reviewedBy(status, reviewer);
        assertThat(receipts(coordination.buyer()).get(0)).containsEntry("note", note);
    }

    @Then("the conversation keeps the disputed receipt and its correction")
    public void keptWithCorrection() throws Exception {
        var stored = receipts(coordination.seller());
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0)).containsEntry("id", receipt).containsEntry("status", "disputed")
            .containsEntry("replaced_by", stored.get(1).get("id"));
        assertThat(stored.get(1)).containsEntry("status", "sent").containsEntry("replaces_id", receipt);
    }

    @Then("the declaration is refused because the receipt is {word}'s own")
    public void refusedOwn(String author) throws Exception {
        assertThat(world.status()).isEqualTo(403);
        assertThat(world.<String>json("$.code")).isEqualTo("evidence.own");
        assertThat(receipts(author).get(0).get("author_id")).isEqualTo(world.student(author).id().toString());
    }

    @Then("the receipt is still {string}")
    public void stillInStatus(String status) throws Exception {
        assertThat(receipts(coordination.seller()).get(0)).containsEntry("status", status);
    }

    private void attach(String payer, MockMultipartFile file, Map<String, String> details) throws Exception {
        var fields = new HashMap<>(details);
        fields.put("dealId", (String) coordination.shownDeal(payer).get("dealId"));
        world.upload("/api/conversations/" + coordination.conversation() + "/payment-evidences", payer, file, fields);
    }

    private List<Map<String, Object>> receipts(String student) throws Exception {
        world.call(HttpMethod.GET, "/api/conversations/" + coordination.conversation() + "/payment-evidences", student, null);
        assertThat(world.status()).isEqualTo(200);
        return world.json("$");
    }

    private static MockMultipartFile png() throws Exception {
        return new MockMultipartFile("file", "comprobante.png", "image/png", SyntheticImages.encoded("png"));
    }
}
