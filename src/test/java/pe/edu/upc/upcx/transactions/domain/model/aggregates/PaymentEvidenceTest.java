package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.EvidenceStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentMethod;

class PaymentEvidenceTest {
    private static final UUID BUYER = UUID.randomUUID();
    private static final UUID SELLER = UUID.randomUUID();
    private static final UUID DEAL = UUID.randomUUID();

    private static PaymentEvidence sentByBuyer() {
        return PaymentEvidence.attach(UUID.randomUUID(), DEAL, BUYER, UUID.randomUUID(), PaymentDetails.of("yape", "40.00", "4821"), null);
    }

    private static PaymentEvidence stored(EvidenceStatus status, boolean replaced) {
        return new PaymentEvidence(UUID.randomUUID(), UUID.randomUUID(), DEAL, BUYER, UUID.randomUUID(), PaymentDetails.of(null, null, null),
            null, replaced, status, status == EvidenceStatus.SENT ? null : SELLER, null);
    }

    private static void assertRejected(Executable action, DomainException.Kind kind, String code) {
        assertThatThrownBy(action::execute).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.kind()).isEqualTo(kind);
            assertThat(error.code()).isEqualTo(code);
        });
    }

    @Test
    void aReceiptWaitsAsSentWithWhatThePayerDeclared() {
        var evidence = sentByBuyer();
        assertThat(evidence.status()).isEqualTo(EvidenceStatus.SENT);
        assertThat(evidence.details()).isEqualTo(new PaymentDetails(PaymentMethod.YAPE, new BigDecimal("40.00"), "4821"));
        assertThat(evidence.reviewerId()).isNull();
    }

    @Test
    void theOtherParticipantAnswersOnce() {
        var received = sentByBuyer();
        received.declareReceived(SELLER);
        assertThat(received.status()).isEqualTo(EvidenceStatus.RECEIVED);
        assertThat(received.reviewerId()).isEqualTo(SELLER);
        assertRejected(() -> received.dispute(SELLER, "Tarde"), DomainException.Kind.CONFLICT, "evidence.already_reviewed");

        var disputed = sentByBuyer();
        disputed.dispute(SELLER, "  No veo el abono en mi cuenta ");
        assertThat(disputed.status()).isEqualTo(EvidenceStatus.DISPUTED);
        assertThat(disputed.note()).isEqualTo("No veo el abono en mi cuenta");
        assertRejected(() -> disputed.declareReceived(SELLER), DomainException.Kind.CONFLICT, "evidence.already_reviewed");
    }

    @Test
    void nobodyAnswersTheirOwnReceiptNorOneAlreadyCorrected() {
        assertRejected(() -> sentByBuyer().declareReceived(BUYER), DomainException.Kind.FORBIDDEN, "evidence.own");
        assertRejected(() -> stored(EvidenceStatus.SENT, true).declareReceived(SELLER), DomainException.Kind.CONFLICT, "evidence.already_replaced");
    }

    @Test
    void onlyItsAuthorCorrectsAReceiptOfTheSameDealThatWasNotReceived() {
        stored(EvidenceStatus.DISPUTED, false).ensureCorrectableBy(BUYER, DEAL);
        stored(EvidenceStatus.SENT, false).ensureCorrectableBy(BUYER, DEAL);
        assertRejected(() -> stored(EvidenceStatus.SENT, false).ensureCorrectableBy(SELLER, DEAL), DomainException.Kind.INVALID, "evidence.replace_invalid");
        assertRejected(() -> stored(EvidenceStatus.SENT, false).ensureCorrectableBy(BUYER, UUID.randomUUID()), DomainException.Kind.INVALID, "evidence.replace_invalid");
        assertRejected(() -> stored(EvidenceStatus.RECEIVED, false).ensureCorrectableBy(BUYER, DEAL), DomainException.Kind.CONFLICT, "evidence.already_received");
        assertRejected(() -> stored(EvidenceStatus.DISPUTED, true).ensureCorrectableBy(BUYER, DEAL), DomainException.Kind.CONFLICT, "evidence.already_replaced");
    }

    @Test
    void theDeclaredDetailsAreOptionalButWellFormed() {
        assertThat(PaymentDetails.of(" ", "", null)).isEqualTo(new PaymentDetails(null, null, null));
        assertThat(PaymentDetails.of("plin", " 12.5 ", " a1B ").amount()).isEqualByComparingTo("12.50");
        assertRejected(() -> PaymentDetails.of("efectivo", null, null), DomainException.Kind.INVALID, "evidence.method_invalid");
        for (var amount : new String[]{"0", "0.00", "-3", "+40", "1e2", "1.234", "100000000", "doce"}) {
            assertRejected(() -> PaymentDetails.of(null, amount, null), DomainException.Kind.INVALID, "evidence.amount_invalid");
        }
        for (var reference : new String[]{"48210", "48-2"}) {
            assertRejected(() -> PaymentDetails.of(null, null, reference), DomainException.Kind.INVALID, "evidence.reference_invalid");
        }
    }
}
