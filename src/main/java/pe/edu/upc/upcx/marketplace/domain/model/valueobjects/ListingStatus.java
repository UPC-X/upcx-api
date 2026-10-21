package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Available and reserved listings are in the catalog; paused ones wait; sold and withdrawn ones only remain in history. */
public enum ListingStatus {
    AVAILABLE("available"), PAUSED("paused"), RESERVED("reserved"), SOLD("sold"), WITHDRAWN("withdrawn");

    private final String value;

    ListingStatus(String value) { this.value = value; }

    public String value() { return value; }

    public static ListingStatus of(String value) {
        for (var status : values()) if (status.value.equals(value)) return status;
        throw new IllegalArgumentException("Unknown listing status: " + value);
    }

    /** The statuses a seller sets by hand. Reservations follow deals and withdrawals have their own operation. */
    public static ListingStatus chosenBySeller(String value) {
        for (var status : new ListingStatus[]{AVAILABLE, PAUSED, SOLD}) if (status.value.equals(value)) return status;
        throw DomainException.invalid("listing.status_invalid");
    }
}
