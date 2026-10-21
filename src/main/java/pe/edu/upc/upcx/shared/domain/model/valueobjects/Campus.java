package pe.edu.upc.upcx.shared.domain.model.valueobjects;

import java.util.Arrays;
import java.util.List;

/** UPC campuses. Students, listings and meetings all refer to them by name, so they form a shared kernel. */
public enum Campus {
    MONTERRICO("Monterrico"), SAN_MIGUEL("San Miguel"), SAN_ISIDRO("San Isidro"), VILLA("Villa");

    private final String value;

    Campus(String value) { this.value = value; }

    public String value() { return value; }

    public static List<String> all() { return Arrays.stream(values()).map(Campus::value).toList(); }

    public static boolean isValid(String value) { return all().contains(value); }
}
