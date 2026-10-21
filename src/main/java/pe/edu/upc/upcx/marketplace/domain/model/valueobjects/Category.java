package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import java.util.Arrays;
import java.util.List;

/** Catalog categories, stored by their Spanish label. */
public enum Category {
    TECHNOLOGY("Tecnología"), BOOKS("Libros"), CLOTHING("Ropa"), OTHER("Otros");

    private final String value;

    Category(String value) { this.value = value; }

    public String value() { return value; }

    public static List<String> all() { return Arrays.stream(values()).map(Category::value).toList(); }

    public static boolean isValid(String value) { return all().contains(value); }
}
