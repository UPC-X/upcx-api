package pe.edu.upc.upcx.iam.domain.model.valueobjects;

/** What a sign-up typed and accepted; it reaches the account only when its own challenge is completed. */
public record PendingSignup(String pendingName, String pendingPasswordHash, String pendingTermsVersion) {
    @Override public String toString() { return "PendingSignup[" + pendingName + "]"; }
}
