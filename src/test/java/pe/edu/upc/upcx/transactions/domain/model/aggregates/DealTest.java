package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealAction;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

class DealTest {
    private static final Instant NOW = Instant.parse("2026-10-20T15:00:00Z");
    private static final UUID BUYER = UUID.randomUUID();

    private static DealTerms terms(String point, Instant meeting) {
        return new DealTerms(new BigDecimal("60.00"), "Monterrico", point, OffsetDateTime.ofInstant(meeting, ZoneOffset.ofHours(-5)));
    }

    private static Deal proposedByBuyer() {
        return Deal.propose(UUID.randomUUID(), BUYER, true, terms("Biblioteca", NOW.plusSeconds(86_400)));
    }

    private static Deal agreed() {
        var deal = proposedByBuyer();
        deal.accept(false, NOW);
        return deal;
    }

    private static void assertRejected(Executable action, DomainException.Kind kind, String code) {
        assertThatThrownBy(action::execute).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.kind()).isEqualTo(kind);
            assertThat(error.code()).isEqualTo(code);
        });
    }

    @Test
    void aProposalIsAcceptedOnlyByWhoeverProposedIt() {
        var deal = proposedByBuyer();
        assertThat(deal.status()).isEqualTo(DealStatus.PROPOSED);
        assertThat(deal.buyerAccepted()).isTrue();
        assertThat(deal.sellerAccepted()).isFalse();
        assertThat(deal.proposerId()).isEqualTo(BUYER);
    }

    @Test
    void theCounterpartsAcceptanceAgreesTheDeal() {
        var deal = proposedByBuyer();
        assertThat(deal.accept(true, NOW)).isFalse();
        assertThat(deal.status()).isEqualTo(DealStatus.PROPOSED);
        assertThat(deal.accept(false, NOW)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        assertRejected(() -> deal.accept(false, NOW), DomainException.Kind.CONFLICT, "deal.not_awaiting_acceptance");
    }

    @Test
    void aMeetingThatAlreadyPassedCannotBeAccepted() {
        var deal = proposedByBuyer();
        assertRejected(() -> deal.accept(false, NOW.plusSeconds(2 * 86_400)), DomainException.Kind.CONFLICT, "deal.meeting_passed");
        assertThat(deal.sellerAccepted()).isFalse();
    }

    @Test
    void bothConfirmationsCompleteAnAgreedDeal() {
        var proposed = proposedByBuyer();
        assertRejected(() -> proposed.confirmDelivery(true), DomainException.Kind.CONFLICT, "deal.not_agreed");

        var deal = agreed();
        assertThat(deal.confirmDelivery(false)).isFalse();
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        assertThat(deal.confirmDelivery(true)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.COMPLETED);
    }

    @Test
    void aRevisionNeedsTheCounterpartToAcceptTheNewTerms() {
        var deal = agreed();
        deal.revise(terms("Patio", NOW.plusSeconds(2 * 86_400)), false);
        assertThat(deal.status()).isEqualTo(DealStatus.PROPOSED);
        assertThat(deal.sellerAccepted()).isTrue();
        assertThat(deal.buyerAccepted()).isFalse();
        assertThat(deal.terms().meetingPoint()).isEqualTo("Patio");
        assertThat(deal.proposerId()).isEqualTo(BUYER);
    }

    @Test
    void aDeclaredDeliveryCannotBeErasedByRevising() {
        var deal = agreed();
        deal.confirmDelivery(true);
        assertRejected(() -> deal.revise(terms("Patio", NOW.plusSeconds(86_400)), false), DomainException.Kind.CONFLICT, "deal.delivery_declared");
    }

    @Test
    void closedDealsCannotBeRevisedAndCompletedOnesCannotBeCancelled() {
        var cancelled = agreed();
        cancelled.cancel();
        assertThat(cancelled.status()).isEqualTo(DealStatus.CANCELLED);
        assertRejected(() -> cancelled.revise(terms("Patio", NOW.plusSeconds(86_400)), true), DomainException.Kind.CONFLICT, "deal.closed");

        var completed = agreed();
        completed.confirmDelivery(true);
        completed.confirmDelivery(false);
        assertRejected(completed::cancel, DomainException.Kind.CONFLICT, "deal.completed");
        assertRejected(() -> completed.revise(terms("Patio", NOW.plusSeconds(86_400)), true), DomainException.Kind.CONFLICT, "deal.closed");
    }

    @Test
    void reviewsOpenOnlyAfterBothConfirmTheDelivery() {
        var deal = agreed();
        assertRejected(deal::ensureReviewable, DomainException.Kind.CONFLICT, "review.not_completed");
        deal.confirmDelivery(true);
        deal.confirmDelivery(false);
        deal.ensureReviewable();
    }

    @Test
    void termsMustMeetAtTheListingCampusAndInTheFuture() {
        var terms = terms(" Biblioteca ", NOW.plusSeconds(60));
        assertThat(terms.meetingPoint()).isEqualTo("Biblioteca");
        terms.requireFitFor("Monterrico", NOW);
        assertRejected(() -> terms.requireFitFor("Villa", NOW), DomainException.Kind.INVALID, "deal.campus_mismatch");
        assertRejected(() -> terms.requireFitFor("Monterrico", NOW.plusSeconds(60)), DomainException.Kind.INVALID, "deal.meeting_not_future");
    }

    @Test
    void unknownActionsAreRejected() {
        assertThat(DealAction.of("confirm")).isEqualTo(DealAction.CONFIRM);
        assertRejected(() -> DealAction.of("finish"), DomainException.Kind.INVALID, "deal.action_unknown");
    }
}
