package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import java.util.Arrays;
import java.util.List;

public enum ListingType {
    PRODUCT("product"), SERVICE("service"), TUTORING("tutoring");

    private final String value;

    ListingType(String value) { this.value = value; }

    public String value() { return value; }

    public static List<String> all() { return Arrays.stream(values()).map(ListingType::value).toList(); }

    public static boolean isValid(String value) { return all().contains(value); }
}
