package pe.edu.upc.upcx.marketplace.domain.model.aggregates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingDetails;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingPhotos;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

class ListingTest {
    private static final UUID SELLER = UUID.randomUUID();

    private static ListingDetails book() {
        return ListingDetails.of(" Cálculo I ", " Libro sintético ", new BigDecimal("30.00"), "Monterrico", "Libros", "Usado", null, false);
    }

    private static Listing published() {
        return Listing.publish(SELLER, book(), new ListingPhotos(List.of(UUID.randomUUID(), UUID.randomUUID())));
    }

    private static void assertRejected(Executable action, DomainException.Kind kind, String code) {
        assertThatThrownBy(action::execute).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.kind()).isEqualTo(kind);
            assertThat(error.code()).isEqualTo(code);
        });
    }

    @Test
    void aPublishedListingIsAvailableWithItsFirstPhotoAsCover() {
        var listing = published();
        assertThat(listing.status()).isEqualTo(ListingStatus.AVAILABLE);
        assertThat(listing.cover()).isEqualTo(listing.photos().get(0));
        assertThat(listing.details().title()).isEqualTo("Cálculo I");
        assertThat(listing.details().type()).isEqualTo("product");
    }

    @Test
    void onlyTheSellerEditsAndNeverWhileADealHoldsTheListing() {
        var listing = published();
        assertRejected(() -> listing.ensureEditableBy(UUID.randomUUID()), DomainException.Kind.FORBIDDEN, "access.not_yours");
        listing.ensureEditableBy(SELLER);
        listing.reserveFor(UUID.randomUUID());
        assertRejected(() -> listing.ensureEditableBy(SELLER), DomainException.Kind.CONFLICT, "listing.locked");
    }

    @Test
    void sellersMoveBetweenAvailablePausedAndSold() {
        var listing = published();
        assertThat(listing.changeStatus(ListingStatus.AVAILABLE)).isFalse();
        assertThat(listing.changeStatus(ListingStatus.PAUSED)).isTrue();
        assertThat(listing.changeStatus(ListingStatus.AVAILABLE)).isTrue();
        assertThat(listing.changeStatus(ListingStatus.SOLD)).isTrue();
        assertRejected(() -> listing.changeStatus(ListingStatus.AVAILABLE), DomainException.Kind.CONFLICT, "listing.status_change_not_allowed");
        assertRejected(() -> ListingStatus.chosenBySeller("reserved"), DomainException.Kind.INVALID, "listing.status_invalid");
    }

    @Test
    void aWithdrawnListingStaysWithdrawn() {
        var listing = published();
        listing.withdraw();
        assertRejected(() -> listing.changeStatus(ListingStatus.PAUSED), DomainException.Kind.CONFLICT, "listing.withdrawn");
        assertRejected(() -> listing.revise(book(), new ListingPhotos(List.of(UUID.randomUUID()))), DomainException.Kind.CONFLICT, "listing.withdrawn");
    }

    @Test
    void theReservationFollowsTheDealThatHoldsIt() {
        var listing = published();
        var deal = UUID.randomUUID();
        var other = UUID.randomUUID();
        assertThat(listing.reserveFor(deal)).isTrue();
        assertThat(listing.status()).isEqualTo(ListingStatus.RESERVED);
        assertRejected(() -> listing.reserveFor(other), DomainException.Kind.CONFLICT, "deal.reserved_elsewhere");
        assertThat(listing.releaseReservationOf(other)).isFalse();
        assertThat(listing.isReservedFor(deal)).isTrue();
        assertRejected(() -> listing.sellThrough(other), DomainException.Kind.FORBIDDEN, "access.not_yours");

        assertThat(listing.releaseReservationOf(deal)).isTrue();
        assertThat(listing.status()).isEqualTo(ListingStatus.AVAILABLE);
        assertThat(listing.reservedDealId()).isNull();

        listing.reserveFor(deal);
        assertThat(listing.sellThrough(deal)).isTrue();
        assertThat(listing.status()).isEqualTo(ListingStatus.SOLD);
        assertThat(listing.isHeldBy(deal)).isTrue();
    }

    @Test
    void aContinuousOfferStaysAvailableThroughEveryDeal() {
        var details = ListingDetails.of("Tutoría de Cálculo", "Clases sintéticas", new BigDecimal("25.00"), "Monterrico", "Otros", null, "tutoring", true);
        var listing = Listing.publish(SELLER, details, new ListingPhotos(List.of(UUID.randomUUID())));
        var deal = UUID.randomUUID();
        assertThat(listing.reserveFor(deal)).isFalse();
        assertThat(listing.sellThrough(deal)).isFalse();
        assertThat(listing.status()).isEqualTo(ListingStatus.AVAILABLE);
        assertThat(listing.reservedDealId()).isNull();
        assertRejected(() -> listing.changeStatus(ListingStatus.SOLD), DomainException.Kind.CONFLICT, "listing.continuous_not_sold");
        assertThat(listing.changeStatus(ListingStatus.PAUSED)).isTrue();
    }

    @Test
    void conversationsOpenOnlyOnAvailableListingsOfSomeoneElse() {
        var listing = published();
        assertRejected(() -> listing.ensureOpenTo(SELLER), DomainException.Kind.INVALID, "listing.own");
        listing.ensureOpenTo(UUID.randomUUID());
        listing.changeStatus(ListingStatus.PAUSED);
        assertRejected(() -> listing.ensureOpenTo(UUID.randomUUID()), DomainException.Kind.CONFLICT, "listing.unavailable");
    }

    @Test
    void onlyProductsDeclareACondition() {
        var service = ListingDetails.of("Clases", "Tutoría sintética", BigDecimal.ZERO, "Villa", "Otros", " ", "service", false);
        assertThat(service.condition()).isNull();
        assertRejected(() -> ListingDetails.of("Clases", "Tutoría", BigDecimal.ONE, "Villa", "Otros", "Usado", "tutoring", false),
            DomainException.Kind.INVALID, "listing.condition_not_applicable");
        assertRejected(() -> ListingDetails.of("Libro", "Sin estado", BigDecimal.ONE, "Villa", "Libros", null, "product", false),
            DomainException.Kind.INVALID, "listing.condition_required");
        assertRejected(() -> ListingDetails.of("Libro", "Otro campus", BigDecimal.ONE, "Lima", "Libros", "Usado", "product", false),
            DomainException.Kind.INVALID, "listing.classification_invalid");
    }

    @Test
    void photosAreOneToFiveDistinctImagesWithTheCoverFirst() {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        assertThat(ListingPhotos.of(first, null).ids()).containsExactly(first);
        assertThat(ListingPhotos.of(first, List.of(first, second)).cover()).isEqualTo(first);
        assertRejected(() -> ListingPhotos.of(second, List.of(first, second)), DomainException.Kind.INVALID, "listing.cover_not_first");
        assertRejected(() -> ListingPhotos.of(null, List.of()), DomainException.Kind.INVALID, "listing.photos_invalid");
        assertRejected(() -> ListingPhotos.of(null, List.of(first, first)), DomainException.Kind.INVALID, "listing.photos_invalid");
        var six = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertRejected(() -> ListingPhotos.of(null, six), DomainException.Kind.INVALID, "listing.photos_invalid");
    }
}
