package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.Review;

@Repository
public class ReviewRepository {
    private final JdbcClient db;

    public ReviewRepository(JdbcClient db) { this.db = db; }

    public boolean exists(UUID dealId, UUID reviewer) {
        return db.sql("SELECT count(*) FROM reviews WHERE deal_id=? AND reviewer_id=?").params(dealId, reviewer).query(Integer.class).single() > 0;
    }

    public void insert(Review review) {
        db.sql("INSERT INTO reviews(id,deal_id,reviewer_id,rating,comment) VALUES (?,?,?,?,?)")
            .params(review.id(), review.dealId(), review.reviewerId(), review.rating(), review.comment()).update();
    }
}
