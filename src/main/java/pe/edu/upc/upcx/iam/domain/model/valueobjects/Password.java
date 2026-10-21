package pe.edu.upc.upcx.iam.domain.model.valueobjects;

import java.nio.charset.StandardCharsets;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A password a student typed. BCrypt reads at most 72 bytes, so longer ones would be silently truncated. */
public record Password(String value) {
    public Password {
        if (value.length() < 12 || value.getBytes(StandardCharsets.UTF_8).length > 72) throw DomainException.invalid("auth.password_length");
    }

    @Override public String toString() { return "Password[***]"; }
}
