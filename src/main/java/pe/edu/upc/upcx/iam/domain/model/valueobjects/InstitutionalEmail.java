package pe.edu.upc.upcx.iam.domain.model.valueobjects;

import java.util.Locale;
import java.util.regex.Pattern;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A normalized address of the exact {@code @upc.edu.pe} domain; no other mailbox can hold an account. */
public record InstitutionalEmail(String value) {
    private static final Pattern FORMAT = Pattern.compile("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@upc\\.edu\\.pe");

    public InstitutionalEmail {
        if (value.length() > 254 || !FORMAT.matcher(value).matches()) throw DomainException.invalid("auth.email_not_institutional");
    }

    public static InstitutionalEmail of(String address) { return new InstitutionalEmail(address.strip().toLowerCase(Locale.ROOT)); }

    /** The local part, shown as the name of an account until its owner chooses one. */
    public String provisionalName() {
        var local = value.substring(0, value.indexOf('@'));
        return local.length() > 80 ? local.substring(0, 80) : local;
    }
}
