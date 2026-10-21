package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import java.util.Arrays;
import java.util.List;

/** How used a product is. Stored by its Spanish label, which is also the value clients send. */
public enum ListingCondition {
    NEW("Nuevo"), LIKE_NEW("Como nuevo"), USED("Usado");

    private final String value;

    ListingCondition(String value) { this.value = value; }

    public String value() { return value; }

    public static List<String> all() { return Arrays.stream(values()).map(ListingCondition::value).toList(); }

    public static boolean isValid(String value) { return all().contains(value); }
}
