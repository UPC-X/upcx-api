package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

/** A receipt waits as sent until the other participant declares the money received or disputes it. */
public enum EvidenceStatus {
    SENT("sent"), RECEIVED("received"), DISPUTED("disputed");

    private final String value;

    EvidenceStatus(String value) { this.value = value; }

    public String value() { return value; }

    public static EvidenceStatus of(String value) {
        for (var status : values()) if (status.value.equals(value)) return status;
        throw new IllegalArgumentException("Unknown receipt status: " + value);
    }
}
