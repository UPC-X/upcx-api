package pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.iam.domain.model.entities.Challenge;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.ChallengePurpose;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.PendingSignup;

@Repository
public class ChallengeRepository {
    private final JdbcClient db;

    public ChallengeRepository(JdbcClient db) { this.db = db; }

    public Optional<UUID> findStudentId(UUID id, ChallengePurpose purpose) {
        return db.sql("SELECT student_id FROM challenges WHERE id = ? AND purpose = ?")
            .params(id, purpose.value()).query(UUID.class).optional();
    }

    public Optional<Challenge> findForUpdate(UUID id, ChallengePurpose purpose) {
        return db.sql("SELECT * FROM challenges WHERE id = ? AND purpose = ? FOR UPDATE")
            .params(id, purpose.value()).query(ChallengeRepository::challenge).optional();
    }

    /** The sign-up a previous verification code carries, only if that code belongs to this student. */
    public Optional<PendingSignup> findPendingSignup(UUID id, UUID studentId) {
        return db.sql("SELECT pending_name, pending_password_hash, pending_terms_version FROM challenges WHERE id = ? AND student_id = ? AND purpose = 'verify' AND pending_password_hash IS NOT NULL")
            .params(id, studentId).query(PendingSignup.class).optional();
    }

    public int countLastMinute(UUID studentId) {
        return db.sql("SELECT count(*) FROM challenges WHERE student_id = ? AND created_at > now() - interval '1 minute'")
            .param(studentId).query(Integer.class).single();
    }

    public int countLastDay(UUID studentId) {
        return db.sql("SELECT count(*) FROM challenges WHERE student_id = ? AND created_at > now() - interval '1 day'")
            .param(studentId).query(Integer.class).single();
    }

    public void insert(Challenge c) {
        db.sql("INSERT INTO challenges(id,student_id,purpose,secret_hash,expires_at,pending_name,pending_password_hash,pending_terms_version) VALUES (?,?,?,?,?,?,?,?)")
            .params(c.id(), c.studentId(), c.purpose().value(), c.secretHash(), OffsetDateTime.ofInstant(c.expiresAt(), ZoneOffset.UTC),
                c.pending() == null ? null : c.pending().pendingName(), c.pending() == null ? null : c.pending().pendingPasswordHash(),
                c.pending() == null ? null : c.pending().pendingTermsVersion()).update();
    }

    public void saveAttempt(Challenge c) {
        db.sql("UPDATE challenges SET attempts = ?, used = ? WHERE id = ?").params(c.attempts(), c.used(), c.id()).update();
    }

    /** Requesting a new code voids the previous one of the same purpose. */
    public void invalidate(UUID studentId, ChallengePurpose purpose) {
        db.sql("UPDATE challenges SET used = true WHERE student_id = ? AND purpose = ?").params(studentId, purpose.value()).update();
    }

    public void invalidateOpen(UUID studentId) {
        db.sql("UPDATE challenges SET used = true WHERE student_id = ? AND NOT used").param(studentId).update();
    }

    /** A code that never reached its mailbox must not count against the student's limits. */
    public void delete(UUID id) {
        db.sql("DELETE FROM challenges WHERE id = ?").param(id).update();
    }

    public void deleteAllFor(UUID studentId) {
        db.sql("DELETE FROM challenges WHERE student_id = ?").param(studentId).update();
    }

    /** Codes that expired more than {@code retention} ago, used or not. */
    public int deleteExpiredLongerThan(Duration retention) {
        return db.sql("DELETE FROM challenges WHERE expires_at < ?").param(OffsetDateTime.now(ZoneOffset.UTC).minus(retention)).update();
    }

    private static Challenge challenge(ResultSet rs, int row) throws SQLException {
        var pendingHash = rs.getString("pending_password_hash");
        return new Challenge(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class),
            ChallengePurpose.of(rs.getString("purpose")), rs.getString("secret_hash"),
            rs.getObject("expires_at", OffsetDateTime.class).toInstant(), rs.getInt("attempts"), rs.getBoolean("used"),
            pendingHash == null ? null : new PendingSignup(rs.getString("pending_name"), pendingHash, rs.getString("pending_terms_version")));
    }
}
