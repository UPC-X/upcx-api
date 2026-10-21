package pe.edu.upc.upcx.support.infrastructure.persistence.jdbc;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.support.domain.model.aggregates.Report;

@Repository
public class ReportRepository {
    private final JdbcClient db;
    public ReportRepository(JdbcClient db) { this.db = db; }

    /** The caller has locked the listing before checking and inserting, so concurrent reports serialize. */
    public boolean hasOpen(UUID student, UUID listing) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM reports WHERE reporter_id=? AND listing_id=? AND status IN ('open','reviewing'))")
            .params(student, listing).query(Boolean.class).single();
    }

    public Map<String,Object> insert(Report report) {
        return db.sql("INSERT INTO reports(id,reporter_id,listing_id,reason,detail) VALUES (?,?,?,?,?)"
            + " RETURNING id,listing_id,reason,detail,status,created_at")
            .params(report.id(), report.reporterId(), report.listingId(), report.reason(), report.detail()).query().singleRow();
    }
}
