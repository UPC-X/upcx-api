package pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Read models are plain rows with snake_case columns, which is also the shape the API publishes. */
public final class JdbcRows {
    private JdbcRows() {}

    /** The first row of a query, or 404 when there is none. */
    public static Map<String,Object> single(JdbcClient db, String sql, Object... args) {
        return db.sql(sql).params(args).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> DomainException.notFound("resource.not_found"));
    }
}
