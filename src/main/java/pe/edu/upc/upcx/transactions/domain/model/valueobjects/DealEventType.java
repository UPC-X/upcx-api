package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

/** The steps a deal's record shows, in the words the API returns. Only {@code expired} is taken by the system. */
public enum DealEventType {
    PROPOSED("proposed"), REVISED("revised"), ACCEPTED("accepted"), CONFIRMED("confirmed"), CANCELLED("cancelled"),
    NO_SHOW_REPORTED("no_show_reported"), EXPIRED("expired");

    private final String value;

    DealEventType(String value) { this.value = value; }

    public String value() { return value; }
}
