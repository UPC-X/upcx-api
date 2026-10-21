package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Deals and reviews as stored, for the conversation detail. */
@Repository
public class DealQueryRepository {
    private final JdbcClient db;

    public DealQueryRepository(JdbcClient db) { this.db = db; }

    public Map<String,Object> byConversation(UUID conversationId) {
        return db.sql("SELECT * FROM deals WHERE conversation_id=?").param(conversationId).query().listOfRows().stream().findFirst().orElse(null);
    }

    public List<Map<String,Object>> reviewsOf(UUID conversationId) {
        return db.sql("SELECT r.* FROM reviews r JOIN deals d ON d.id=r.deal_id WHERE d.conversation_id=?").param(conversationId).query().listOfRows();
    }
}
