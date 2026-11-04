package pe.edu.upc.upcx.marketplace.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.marketplace.application.internal.outboundservices.ListingCoordinations;
import pe.edu.upc.upcx.marketplace.domain.model.aggregates.Listing;
import pe.edu.upc.upcx.marketplace.domain.model.commands.SaveListingCommand;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingPhotos;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingStatus;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.FavoriteRepository;
import pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc.ListingRepository;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@Service
public class ListingCommandService {
    private final ListingRepository listings;
    private final FavoriteRepository favorites;
    private final ListingCoordinations coordinations;
    private final MediaContextFacade media;

    public ListingCommandService(ListingRepository listings, FavoriteRepository favorites, ListingCoordinations coordinations, MediaContextFacade media) {
        this.listings = listings; this.favorites = favorites; this.coordinations = coordinations; this.media = media;
    }

    @Transactional
    public UUID publish(UUID seller, SaveListingCommand command) {
        var details = command.details();
        var photos = command.photos();
        requireOwnPhotos(seller, photos);
        var listing = Listing.publish(seller, details, photos);
        listings.insert(listing);
        return listing.id();
    }

    @Transactional
    public void update(UUID seller, UUID id, SaveListingCommand command) {
        var listing = editable(seller, id);
        listing.ensureNotWithdrawn();
        var details = command.details();
        var photos = command.photos();
        requireOwnPhotos(seller, photos);
        listing.revise(details, photos);
        listings.update(listing);
    }

    @Transactional
    public void withdraw(UUID seller, UUID id) {
        var listing = editable(seller, id);
        listing.withdraw();
        listings.saveStatus(listing);
    }

    @Transactional
    public void changeStatus(UUID seller, UUID id, String target) {
        var status = ListingStatus.chosenBySeller(target);
        var listing = editable(seller, id);
        if (listing.changeStatus(status)) listings.saveStatus(listing);
    }

    @Transactional
    public void favorite(UUID student, UUID id) {
        locked(id).ensureNotWithdrawn();
        favorites.add(student, id);
    }

    public void unfavorite(UUID student, UUID id) { favorites.remove(student, id); }

    // A deal that is still open may reserve the listing at any moment, so its terms must stay as offered.
    private Listing editable(UUID seller, UUID id) {
        var listing = locked(id);
        listing.ensureEditableBy(seller);
        if (coordinations.hasActiveFor(id)) throw DomainException.conflict("listing.active_deals");
        return listing;
    }

    private Listing locked(UUID id) {
        return listings.findForUpdate(id).orElseThrow(() -> DomainException.notFound("resource.not_found"));
    }

    private void requireOwnPhotos(UUID seller, ListingPhotos photos) {
        for (var photo : photos.ids().stream().sorted().toList()) media.requireListingPhoto(photo, seller);
    }
}
