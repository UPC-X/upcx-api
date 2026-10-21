package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The deals of a conversation as stored, with their steps and reviews, for the conversation detail. */
@Repository
public class DealQueryRepository {
    private final JdbcClient db;

    public DealQueryRepository(JdbcClient db) { this.db = db; }

    /** Newest first, so the first one is the conversation's current deal. */
    public List<Map<String,Object>> byConversation(UUID conversationId) {
        var deals = db.sql("SELECT d.*,(l.status='reserved' AND l.reserved_deal_id IS NOT DISTINCT FROM d.id) AS holds_reservation"
                + " FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id"
                + " WHERE d.conversation_id=? ORDER BY d.created_at DESC,d.id DESC")
            .param(conversationId).query().listOfRows();
        if (deals.isEmpty()) return deals;
        var steps = byDeal(db.sql("SELECT e.id,e.deal_id,e.actor_id,e.type,e.reason,e.created_at FROM deal_events e JOIN deals d ON d.id=e.deal_id"
            + " WHERE d.conversation_id=? ORDER BY e.created_at,e.id").param(conversationId).query().listOfRows());
        var reviews = byDeal(db.sql("SELECT r.* FROM reviews r JOIN deals d ON d.id=r.deal_id WHERE d.conversation_id=? ORDER BY r.created_at,r.id")
            .param(conversationId).query().listOfRows());
        return deals.stream().map(deal -> {
            var record = new LinkedHashMap<>(deal);
            record.put("events", steps.getOrDefault(deal.get("id"), List.of()));
            record.put("reviews", reviews.getOrDefault(deal.get("id"), List.of()));
            return (Map<String,Object>) record;
        }).toList();
    }

    private static Map<Object, List<Map<String,Object>>> byDeal(List<Map<String,Object>> rows) {
        return rows.stream().collect(Collectors.groupingBy(row -> row.get("deal_id")));
    }
}
