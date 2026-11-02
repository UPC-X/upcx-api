package pe.edu.upc.upcx.iam.domain.model.valueobjects;

/** Clients show the terms beside this same version. Changing their text means raising it, and everyone accepts again. */
public final class CurrentTerms {
    public static final String VERSION = "2026-11";

    private CurrentTerms() {}

    public static boolean is(String version) { return VERSION.equals(version); }
}
