package pe.edu.upc.upcx.analytics.infrastructure.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AnalyticsConsentRepository {
    public record Consent(boolean granted, UUID analyticsId, String version) {}

    private final JdbcClient db;

    public AnalyticsConsentRepository(JdbcClient db) { this.db = db; }

    public Optional<Consent> find(UUID student) {
        return db.sql("SELECT granted, analytics_id, version FROM analytics_consents WHERE student_id=?").param(student)
            .query((rs, n) -> new Consent(rs.getBoolean(1), rs.getObject(2, UUID.class), rs.getString(3))).optional();
    }

    /** Granting again keeps the key a participant already has; withdrawing clears it. */
    public Consent save(UUID student, boolean granted, String version) {
        return db.sql("""
            INSERT INTO analytics_consents(student_id, granted, analytics_id, version) VALUES (?, ?, CASE WHEN ? THEN ? END, ?)
            ON CONFLICT (student_id) DO UPDATE SET granted = EXCLUDED.granted,
              analytics_id = CASE WHEN EXCLUDED.granted THEN coalesce(analytics_consents.analytics_id, EXCLUDED.analytics_id) END,
              version = EXCLUDED.version, updated_at = now()
            RETURNING granted, analytics_id, version""")
            .params(student, granted, granted, UUID.randomUUID(), version)
            .query((rs, n) -> new Consent(rs.getBoolean(1), rs.getObject(2, UUID.class), rs.getString(3))).single();
    }

    public void delete(UUID student) { db.sql("DELETE FROM analytics_consents WHERE student_id=?").param(student).update(); }
}
