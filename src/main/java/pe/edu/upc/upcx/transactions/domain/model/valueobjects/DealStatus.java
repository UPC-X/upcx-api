package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

/** Proposed and agreed deals are still open; completed, cancelled and no-show ones are history. */
public enum DealStatus {
    PROPOSED("proposed"), AGREED("agreed"), COMPLETED("completed"), CANCELLED("cancelled"), NO_SHOW("no_show");

    private final String value;

    DealStatus(String value) { this.value = value; }

    public String value() { return value; }

    public boolean isActive() { return this == PROPOSED || this == AGREED; }

    public static DealStatus of(String value) {
        for (var status : values()) if (status.value.equals(value)) return status;
        throw new IllegalArgumentException("Unknown deal status: " + value);
    }
}
