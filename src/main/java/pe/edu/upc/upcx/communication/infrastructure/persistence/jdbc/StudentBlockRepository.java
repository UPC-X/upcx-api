package pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

@Repository
public class StudentBlockRepository {
    private final JdbcClient db;
    public record BlockPage(List<Map<String,Object>> items, long total) {}

    public StudentBlockRepository(JdbcClient db) { this.db = db; }

    public void add(UUID blocker, UUID blocked) {
        db.sql("INSERT INTO student_blocks(blocker_id,blocked_id) VALUES (?,?) ON CONFLICT DO NOTHING").params(blocker, blocked).update();
    }

    public void remove(UUID blocker, UUID blocked) {
        db.sql("DELETE FROM student_blocks WHERE blocker_id=? AND blocked_id=?").params(blocker, blocked).update();
    }

    public boolean has(UUID blocker, UUID blocked) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM student_blocks WHERE blocker_id=? AND blocked_id=?)")
            .params(blocker, blocked).query(Boolean.class).single();
    }

    /** A block in either direction, or an account that no longer exists on the other side, ends new contact. */
    public boolean contactClosedBetween(UUID one, UUID other) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM student_blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?))"
            + " OR EXISTS (SELECT 1 FROM students WHERE id IN (?,?) AND deleted_at IS NOT NULL)")
            .params(one, other, other, one, one, other).query(Boolean.class).single();
    }

    public void removeAllOf(UUID student) {
        db.sql("DELETE FROM student_blocks WHERE blocker_id=? OR blocked_id=?").params(student, student).update();
    }

    public BlockPage page(UUID blocker, Pagination page) {
        var total = db.sql("SELECT count(*) FROM student_blocks WHERE blocker_id=?").param(blocker).query(Long.class).single();
        var items = db.sql("SELECT b.blocked_id AS student_id,s.name,b.created_at FROM student_blocks b JOIN students s ON s.id=b.blocked_id"
            + " WHERE b.blocker_id=? ORDER BY b.created_at DESC,b.blocked_id DESC LIMIT ? OFFSET ?")
            .params(blocker, page.limit(), page.offset()).query().listOfRows();
        return new BlockPage(items, total);
    }
}
