package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.PaymentEvidence;

/** Receipts and their metadata. The image itself is served through the API, never from storage directly. */
@Repository
public class PaymentEvidenceRepository {
    private final JdbcClient db;

    public PaymentEvidenceRepository(JdbcClient db) { this.db = db; }

    public void insert(PaymentEvidence evidence) {
        db.sql("INSERT INTO payment_evidences(id,conversation_id,deal_id,author_id,image_id,image_purpose) VALUES (?,?,?,?,?,'payment_evidence')")
            .params(evidence.id(), evidence.conversationId(), evidence.dealId(), evidence.authorId(), evidence.imageId()).update();
    }

    public Map<String,Object> metadata(UUID id) {
        var row = db.sql("SELECT id,conversation_id,deal_id,author_id,image_id,created_at FROM payment_evidences WHERE id=?")
            .param(id).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> DomainException.notFound("evidence.not_found"));
        return withImageUrl(row);
    }

    public List<Map<String,Object>> byConversation(UUID conversationId) {
        return db.sql("SELECT id,conversation_id,deal_id,author_id,image_id,created_at FROM payment_evidences WHERE conversation_id=? ORDER BY created_at,id")
            .param(conversationId).query().listOfRows().stream().map(PaymentEvidenceRepository::withImageUrl).toList();
    }

    private static Map<String,Object> withImageUrl(Map<String,Object> row) {
        var result = new LinkedHashMap<>(row);
        result.put("image_url", "/api/payment-evidences/" + row.get("id") + "/image");
        return result;
    }
}
