package pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;

/** Sessions are stored by token digest. Web ones last twelve hours; renewable ones, thirty days since they were last used. */
@Repository
public class SessionRepository {
    private final JdbcClient db;

    public SessionRepository(JdbcClient db) { this.db = db; }

    public void insert(String tokenDigest, UUID studentId) {
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?,now() + interval '12 hours')")
            .params(tokenDigest, studentId).update();
    }

    public void insertRenewable(String tokenDigest, UUID studentId) {
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at,renewable) VALUES (?,?,now() + interval '30 days',true)")
            .params(tokenDigest, studentId).update();
    }

    /** Using a renewable session extends it, at most once a day so that a read does not write on every request. */
    public Optional<Student> findVerifiedStudent(String tokenDigest) {
        return db.sql("""
            WITH renewed AS (
                UPDATE sessions SET expires_at=now() + interval '30 days'
                WHERE token_hash=? AND renewable AND expires_at>now() AND expires_at<now() + interval '29 days'
            )
            SELECT s.* FROM students s JOIN sessions t ON t.student_id=s.id WHERE t.token_hash=? AND t.expires_at>now() AND s.verified""")
            .params(tokenDigest, tokenDigest).query(Student.class).optional();
    }

    public void delete(String tokenDigest) { db.sql("DELETE FROM sessions WHERE token_hash=?").param(tokenDigest).update(); }

    public void deleteAllFor(UUID studentId) { db.sql("DELETE FROM sessions WHERE student_id = ?").param(studentId).update(); }

    /** Sessions past their end no longer authenticate anyone. */
    public int deleteExpired() { return db.sql("DELETE FROM sessions WHERE expires_at <= now()").update(); }
}
