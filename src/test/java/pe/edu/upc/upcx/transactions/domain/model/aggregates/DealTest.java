package pe.edu.upc.upcx.transactions.domain.model.aggregates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.events.DealEvent;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealEventType;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.Participant;

class DealTest {
    private static final Instant NOW = Instant.parse("2026-10-20T15:00:00Z");
    private static final Instant MEETING = NOW.plusSeconds(86_400);
    private static final Duration WAIT = Duration.ofMinutes(15);
    private static final Participant BUYER = new Participant(UUID.randomUUID(), true);
    private static final Participant SELLER = new Participant(UUID.randomUUID(), false);

    private static DealTerms terms(String point, Instant meeting) {
        return new DealTerms(new BigDecimal("60.00"), "Monterrico", point, OffsetDateTime.ofInstant(meeting, ZoneOffset.ofHours(-5)));
    }

    private static Deal proposedByBuyer() {
        return Deal.propose(UUID.randomUUID(), BUYER, terms("Biblioteca", MEETING));
    }

    private static Deal agreed() {
        var deal = proposedByBuyer();
        deal.accept(SELLER, NOW);
        deal.takeEvents();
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
        assertThat(deal.proposerId()).isEqualTo(BUYER.id());
        assertThat(deal.revision()).isEqualTo(1);
        assertThat(deal.takeEvents()).extracting(DealEvent::type, DealEvent::actorId)
            .containsExactly(tuple(DealEventType.PROPOSED, BUYER.id()));
    }

    @Test
    void theCounterpartsAcceptanceAgreesTheDeal() {
        var deal = proposedByBuyer();
        deal.takeEvents();
        assertThat(deal.accept(BUYER, NOW)).isFalse();
        assertThat(deal.takeEvents()).as("accepting again changes nothing").isEmpty();
        assertThat(deal.accept(SELLER, NOW)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        assertThat(deal.takeEvents()).extracting(DealEvent::type).containsExactly(DealEventType.ACCEPTED);
        assertRejected(() -> deal.accept(SELLER, NOW), DomainException.Kind.CONFLICT, "deal.not_awaiting_acceptance");
    }

    @Test
    void aMeetingThatAlreadyPassedCannotBeAccepted() {
        var deal = proposedByBuyer();
        assertRejected(() -> deal.accept(SELLER, MEETING.plusSeconds(86_400)), DomainException.Kind.CONFLICT, "deal.meeting_passed");
        assertThat(deal.sellerAccepted()).isFalse();
    }

    @Test
    void bothConfirmationsCompleteAnAgreedDeal() {
        var proposed = proposedByBuyer();
        assertRejected(() -> proposed.confirmDelivery(BUYER), DomainException.Kind.CONFLICT, "deal.not_agreed");

        var deal = agreed();
        assertThat(deal.confirmDelivery(SELLER)).isFalse();
        assertThat(deal.confirmDelivery(SELLER)).isFalse();
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        assertThat(deal.confirmDelivery(BUYER)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.COMPLETED);
        assertThat(deal.takeEvents()).extracting(DealEvent::type, DealEvent::actorId).containsExactly(
            tuple(DealEventType.CONFIRMED, SELLER.id()),
            tuple(DealEventType.CONFIRMED, BUYER.id()));
    }

    @Test
    void aRevisionNeedsTheCounterpartToAcceptTheNewTerms() {
        var deal = agreed();
        deal.revise(terms("Patio", MEETING.plusSeconds(86_400)), SELLER);
        assertThat(deal.status()).isEqualTo(DealStatus.PROPOSED);
        assertThat(deal.sellerAccepted()).isTrue();
        assertThat(deal.buyerAccepted()).isFalse();
        assertThat(deal.terms().meetingPoint()).isEqualTo("Patio");
        assertThat(deal.proposerId()).isEqualTo(BUYER.id());
        assertThat(deal.revision()).isEqualTo(2);
        assertThat(deal.takeEvents()).extracting(DealEvent::type).containsExactly(DealEventType.REVISED);
    }

    @Test
    void aParticipantAcceptsOnlyTheRevisionTheirScreenShows() {
        var deal = agreed();
        deal.revise(terms("Patio", MEETING), SELLER);
        deal.ensureRevision(null);
        deal.ensureRevision(2);
        assertRejected(() -> deal.ensureRevision(1), DomainException.Kind.CONFLICT, "deal.terms_changed");
    }

    @Test
    void aDeclaredDeliveryCannotBeErasedByRevising() {
        var deal = agreed();
        deal.confirmDelivery(BUYER);
        assertRejected(() -> deal.revise(terms("Patio", MEETING), SELLER), DomainException.Kind.CONFLICT, "deal.delivery_declared");
    }

    @Test
    void aCancellationKeepsItsReasonAndCancellingAgainChangesNothing() {
        var deal = agreed();
        assertThat(deal.cancel(SELLER, "  Me cruzo con un examen  ")).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.CANCELLED);
        assertThat(deal.takeEvents()).extracting(DealEvent::type, DealEvent::reason)
            .containsExactly(tuple(DealEventType.CANCELLED, "Me cruzo con un examen"));
        assertThat(deal.cancel(BUYER, "Otro motivo")).isFalse();
        assertThat(deal.takeEvents()).isEmpty();

        var withoutReason = agreed();
        withoutReason.cancel(BUYER, " ");
        assertThat(withoutReason.takeEvents()).extracting(DealEvent::reason).containsOnlyNulls();
    }

    @Test
    void closedDealsAreHistory() {
        var cancelled = agreed();
        cancelled.cancel(BUYER, null);
        assertRejected(() -> cancelled.revise(terms("Patio", MEETING), BUYER), DomainException.Kind.CONFLICT, "deal.closed");
        assertRejected(() -> cancelled.accept(SELLER, NOW), DomainException.Kind.CONFLICT, "deal.closed");
        assertRejected(() -> cancelled.confirmDelivery(SELLER), DomainException.Kind.CONFLICT, "deal.closed");

        var completed = agreed();
        completed.confirmDelivery(BUYER);
        completed.confirmDelivery(SELLER);
        assertRejected(() -> completed.cancel(BUYER, null), DomainException.Kind.CONFLICT, "deal.completed");
        assertRejected(() -> completed.revise(terms("Patio", MEETING), BUYER), DomainException.Kind.CONFLICT, "deal.completed");
        assertRejected(() -> completed.reportNoShow(BUYER, MEETING.plus(WAIT), WAIT), DomainException.Kind.CONFLICT, "deal.completed");

        var absent = agreed();
        absent.reportNoShow(BUYER, MEETING.plus(WAIT), WAIT);
        assertRejected(() -> absent.cancel(SELLER, null), DomainException.Kind.CONFLICT, "deal.closed");
    }

    @Test
    void aNoShowIsReportedOnlyAfterTheWaitingTimeAndBeforeAnyDelivery() {
        var deal = agreed();
        assertRejected(() -> deal.reportNoShow(BUYER, MEETING.plus(WAIT).minusSeconds(1), WAIT), DomainException.Kind.CONFLICT, "deal.no_show_too_early");
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        deal.reportNoShow(BUYER, MEETING.plus(WAIT), WAIT);
        assertThat(deal.status()).isEqualTo(DealStatus.NO_SHOW);
        assertThat(deal.takeEvents()).extracting(DealEvent::type, DealEvent::actorId)
            .containsExactly(tuple(DealEventType.NO_SHOW_REPORTED, BUYER.id()));

        var delivered = agreed();
        delivered.confirmDelivery(SELLER);
        assertRejected(() -> delivered.reportNoShow(BUYER, MEETING.plus(WAIT), WAIT), DomainException.Kind.CONFLICT, "deal.no_show_after_delivery");

        var proposed = proposedByBuyer();
        assertRejected(() -> proposed.reportNoShow(BUYER, MEETING.plus(WAIT), WAIT), DomainException.Kind.CONFLICT, "deal.not_agreed");
    }

    @Test
    void anAgreedDealNobodyConfirmedExpiresOnlyAfterTheGraceTime() {
        var grace = Duration.ofDays(7);
        var deal = agreed();
        assertThat(deal.expire(MEETING.plus(grace), grace)).as("the grace time is not over yet").isFalse();
        assertThat(deal.status()).isEqualTo(DealStatus.AGREED);
        assertThat(deal.expire(MEETING.plus(grace).plusSeconds(1), grace)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.CANCELLED);
        assertThat(deal.takeEvents()).extracting(DealEvent::type, DealEvent::actorId)
            .containsExactly(tuple(DealEventType.EXPIRED, null));
        assertThat(deal.expire(MEETING.plus(grace).plusSeconds(2), grace)).as("an expired deal is history").isFalse();

        var halfConfirmed = agreed();
        halfConfirmed.confirmDelivery(SELLER);
        halfConfirmed.takeEvents();
        assertThat(halfConfirmed.expire(MEETING.plus(grace).plusSeconds(1), grace)).as("one confirmation keeps it open").isFalse();
        assertThat(halfConfirmed.takeEvents()).isEmpty();

        var proposed = proposedByBuyer();
        assertThat(proposed.expire(MEETING.plus(grace).plusSeconds(1), grace)).as("only agreed deals hold a reservation").isFalse();
    }

    @Test
    void aDealWithoutPlaceOrTimeIsClosedOnThePriceAlone() {
        var terms = new DealTerms(new BigDecimal("60.00"), "Monterrico", "  ", null);
        assertThat(terms.meetingPoint()).as("a blank point counts as none").isNull();
        assertThat(terms.hasMeetingTime()).isFalse();
        terms.requireFitFor("Monterrico", NOW);
        assertRejected(() -> terms.requireFitFor("Villa", NOW), DomainException.Kind.INVALID, "deal.campus_mismatch");

        var deal = Deal.propose(UUID.randomUUID(), BUYER, terms);
        assertThat(deal.agreedAt()).isNull();
        assertThat(deal.accept(SELLER, NOW.plusSeconds(864_000))).as("no meeting can have passed").isTrue();
        assertThat(deal.agreedAt()).isEqualTo(NOW.plusSeconds(864_000));
        assertRejected(() -> deal.reportNoShow(BUYER, NOW.plusSeconds(9_999_999), WAIT), DomainException.Kind.CONFLICT, "deal.no_show_without_time");
    }

    @Test
    void aDealWithoutTimeExpiresCountingFromTheAgreement() {
        var grace = Duration.ofDays(7);
        var deal = Deal.propose(UUID.randomUUID(), BUYER, new DealTerms(new BigDecimal("60.00"), "Monterrico", null, null));
        assertThat(deal.expire(NOW.plus(grace).plusSeconds(1), grace)).as("a proposal never expires this way").isFalse();
        deal.accept(SELLER, NOW);
        assertThat(deal.expire(NOW.plus(grace), grace)).isFalse();
        assertThat(deal.expire(NOW.plus(grace).plusSeconds(1), grace)).isTrue();
        assertThat(deal.status()).isEqualTo(DealStatus.CANCELLED);

        var revised = Deal.propose(UUID.randomUUID(), BUYER, new DealTerms(new BigDecimal("60.00"), "Monterrico", null, null));
        revised.accept(SELLER, NOW);
        revised.revise(new DealTerms(new BigDecimal("55.00"), "Monterrico", null, null), SELLER);
        assertThat(revised.agreedAt()).as("new terms need a new agreement").isNull();
        assertThat(revised.expire(NOW.plus(grace).plusSeconds(1), grace)).isFalse();
    }

    @Test
    void reviewsOpenOnlyAfterBothConfirmTheDelivery() {
        var deal = agreed();
        assertRejected(deal::ensureReviewable, DomainException.Kind.CONFLICT, "review.not_completed");
        deal.confirmDelivery(BUYER);
        deal.confirmDelivery(SELLER);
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
    void stepsAreTakenOnce() {
        var deal = proposedByBuyer();
        assertThat(deal.takeEvents()).hasSize(1);
        assertThat(deal.takeEvents()).isEmpty();
    }
}
