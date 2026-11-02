package pe.edu.upc.upcx.marketplace.infrastructure.persistence.jdbc;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Saving a listing twice keeps the first time it was saved. */
@Repository
public class FavoriteRepository {
    private final JdbcClient db;

    public FavoriteRepository(JdbcClient db) { this.db = db; }

    public void add(UUID student, UUID listing) {
        db.sql("INSERT INTO favorites(student_id,listing_id) VALUES (?,?) ON CONFLICT DO NOTHING").params(student, listing).update();
    }

    public void remove(UUID student, UUID listing) {
        db.sql("DELETE FROM favorites WHERE student_id=? AND listing_id=?").params(student, listing).update();
    }

    /** The student's favorites, and those of anyone else on the student's listings. */
    public void removeAllAround(UUID student) {
        db.sql("DELETE FROM favorites WHERE student_id=? OR listing_id IN (SELECT id FROM listings WHERE seller_id=?)").params(student, student).update();
    }
}
