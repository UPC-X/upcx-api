package pe.edu.upc.upcx.iam.domain.model.valueobjects;

/** What a sign-up typed; it reaches the account only when its own challenge is completed. */
public record PendingSignup(String pendingName, String pendingPasswordHash) {
    @Override public String toString() { return "PendingSignup[" + pendingName + "]"; }
}
