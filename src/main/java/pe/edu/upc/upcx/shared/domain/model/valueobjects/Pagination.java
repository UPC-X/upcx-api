package pe.edu.upc.upcx.shared.domain.model.valueobjects;

import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** A page of a list: up to 100 rows after skipping {@code offset}. */
public record Pagination(int limit, int offset) {
    public Pagination {
        if (limit < 1 || limit > 100 || offset < 0) throw DomainException.invalid("page.invalid");
    }
}
