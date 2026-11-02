package pe.edu.upc.upcx.iam.domain.model.valueobjects;

/** What an emailed code proves: a new sign-up, a password reset, a passwordless sign-in or closing the account. */
public enum ChallengePurpose {
    VERIFY("verify"), RESET("reset"), LOGIN("login"), DELETE("delete");

    private final String value;

    ChallengePurpose(String value) { this.value = value; }

    public String value() { return value; }

    public static ChallengePurpose of(String value) {
        for (var purpose : values()) if (purpose.value.equals(value)) return purpose;
        throw new IllegalArgumentException("Unknown challenge purpose: " + value);
    }
}
