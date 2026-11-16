package pe.edu.upc.upcx.media.domain.model.valueobjects;

/** Listing photos are public; payment receipts are private to the participants of their deal. */
public enum ImagePurpose {
    LISTING("listing"), PAYMENT_EVIDENCE("payment_evidence"), CHAT_PHOTO("chat_photo");

    private final String value;

    ImagePurpose(String value) { this.value = value; }

    public String value() { return value; }

    public static ImagePurpose of(String value) {
        for (var purpose : values()) if (purpose.value.equals(value)) return purpose;
        throw new IllegalArgumentException("Unknown image purpose: " + value);
    }
}
