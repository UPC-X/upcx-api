package pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Accepting the same version again keeps the first time it was accepted. */
@Repository
public class TermsAcceptanceRepository {
    private final JdbcClient db;

    public TermsAcceptanceRepository(JdbcClient db) { this.db = db; }

    public void accept(UUID student, String version) {
        db.sql("INSERT INTO terms_acceptances(student_id,version) VALUES (?,?) ON CONFLICT DO NOTHING").params(student, version).update();
    }

    public boolean hasAccepted(UUID student, String version) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM terms_acceptances WHERE student_id=? AND version=?)").params(student, version).query(Boolean.class).single();
    }
}
