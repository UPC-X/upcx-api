package pe.edu.upc.upcx.marketplace.domain.model.valueobjects;

import java.math.BigDecimal;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Campus;

/**
 * What a seller describes. A product declares its condition; services and tutoring never do. The constructor
 * restores stored listings as they are, so older rows keep loading; new descriptions go through {@link #of}.
 */
public record ListingDetails(String title, String description, BigDecimal price, String campus, String category,
                             String condition, String type, boolean continuous) {
    public static ListingDetails of(String title, String description, BigDecimal price, String campus, String category,
                                    String condition, String type, boolean continuous) {
        var kind = type == null || type.isBlank() ? ListingType.PRODUCT.value() : type.strip();
        var state = condition == null || condition.isBlank() ? null : condition.strip();
        if (!Campus.isValid(campus) || !Category.isValid(category) || !ListingType.isValid(kind)) throw DomainException.invalid("listing.classification_invalid");
        var product = ListingType.PRODUCT.value().equals(kind);
        if (product && (state == null || !ListingCondition.isValid(state))) throw DomainException.invalid("listing.condition_required");
        if (!product && state != null) throw DomainException.invalid("listing.condition_not_applicable");
        return new ListingDetails(title.strip(), description.strip(), price, campus, category, state, kind, continuous);
    }
}
