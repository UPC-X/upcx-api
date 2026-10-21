package pe.edu.upc.upcx.marketplace.domain.model.queries;

import java.math.BigDecimal;
import java.util.Map;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingCondition;
import pe.edu.upc.upcx.marketplace.domain.model.valueobjects.ListingType;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

/** Catalog filters. Empty text filters match everything; prices are inclusive bounds. */
public record SearchListingsQuery(String text, String campus, String category, String condition, String type,
                                  BigDecimal minPrice, BigDecimal maxPrice, String sort, Pagination page) {
    public static final Map<String,String> SORTS = Map.of(
        "recent", "l.created_at DESC,l.id DESC",
        "price_asc", "l.price ASC,l.created_at DESC,l.id DESC",
        "price_desc", "l.price DESC,l.created_at DESC,l.id DESC");

    public SearchListingsQuery {
        if (!SORTS.containsKey(sort)) throw DomainException.invalid("catalog.sort_invalid");
        if (!condition.isEmpty() && !ListingCondition.isValid(condition) || !type.isEmpty() && !ListingType.isValid(type)) throw DomainException.invalid("catalog.filter_invalid");
        if (minPrice != null && minPrice.signum() < 0 || maxPrice != null && maxPrice.signum() < 0) throw DomainException.invalid("catalog.price_negative");
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) throw DomainException.invalid("catalog.price_range_invalid");
    }

    public String orderBy() { return SORTS.get(sort); }
}
