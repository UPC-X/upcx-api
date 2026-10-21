package pe.edu.upc.upcx.iam.domain.model.valueobjects;

/** What an emailed code proves: a new sign-up, a password reset or a passwordless sign-in. */
public enum ChallengePurpose {
    VERIFY("verify"), RESET("reset"), LOGIN("login");

    private final String value;

    ChallengePurpose(String value) { this.value = value; }

    public String value() { return value; }

    public static ChallengePurpose of(String value) {
        for (var purpose : values()) if (purpose.value.equals(value)) return purpose;
        throw new IllegalArgumentException("Unknown challenge purpose: " + value);
    }
}
