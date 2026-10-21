package pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.domain.model.aggregates.PaymentEvidence;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.EvidenceStatus;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentMethod;

/** Receipts and their metadata. The image itself is served through the API, never from storage directly. */
@Repository
public class PaymentEvidenceRepository {
    private static final String METADATA = "SELECT e.id,e.conversation_id,e.deal_id,e.author_id,e.image_id,e.created_at,e.method,e.amount,e.reference,e.status,"
        + "e.reviewed_by,e.reviewed_at,e.note,e.replaces_id,(SELECT r.id FROM payment_evidences r WHERE r.replaces_id=e.id) AS replaced_by FROM payment_evidences e";
    private final JdbcClient db;

    public PaymentEvidenceRepository(JdbcClient db) { this.db = db; }

    public void insert(PaymentEvidence evidence) {
        var d = evidence.details();
        db.sql("INSERT INTO payment_evidences(id,conversation_id,deal_id,author_id,image_id,image_purpose,method,amount,reference,replaces_id) VALUES (?,?,?,?,?,'payment_evidence',?,?,?,?)")
            .params(evidence.id(), evidence.conversationId(), evidence.dealId(), evidence.authorId(), evidence.imageId(),
                d.method() == null ? null : d.method().value(), d.amount(), d.reference(), evidence.replacesId()).update();
    }

    /**
     * The receipt, locked. Whether it was corrected is read after the lock: a correction locks the receipt it
     * corrects before adding its own, so this read sees any correction that won the lock.
     */
    public Optional<PaymentEvidence> findForUpdate(UUID id) {
        var found = db.sql("SELECT * FROM payment_evidences WHERE id=? FOR UPDATE").param(id).query().listOfRows().stream().findFirst();
        if (found.isEmpty()) return Optional.empty();
        var row = found.get();
        var replaced = db.sql("SELECT count(*) FROM payment_evidences WHERE replaces_id=?").param(id).query(Integer.class).single() > 0;
        var method = (String) row.get("method");
        var details = new PaymentDetails(method == null ? null : PaymentMethod.of(method), (BigDecimal) row.get("amount"), (String) row.get("reference"));
        return Optional.of(new PaymentEvidence(id, (UUID) row.get("conversation_id"), (UUID) row.get("deal_id"), (UUID) row.get("author_id"),
            (UUID) row.get("image_id"), details, (UUID) row.get("replaces_id"), replaced, EvidenceStatus.of((String) row.get("status")),
            (UUID) row.get("reviewed_by"), (String) row.get("note")));
    }

    public void saveReview(PaymentEvidence evidence) {
        db.sql("UPDATE payment_evidences SET status=?,reviewed_by=?,reviewed_at=clock_timestamp(),note=? WHERE id=?")
            .params(evidence.status().value(), evidence.reviewerId(), evidence.note(), evidence.id()).update();
    }

    public Map<String,Object> metadata(UUID id) {
        var row = db.sql(METADATA + " WHERE e.id=?").param(id).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> DomainException.notFound("evidence.not_found"));
        return withImageUrl(row);
    }

    public List<Map<String,Object>> byConversation(UUID conversationId) {
        return db.sql(METADATA + " WHERE e.conversation_id=? ORDER BY e.created_at,e.id")
            .param(conversationId).query().listOfRows().stream().map(PaymentEvidenceRepository::withImageUrl).toList();
    }

    private static Map<String,Object> withImageUrl(Map<String,Object> row) {
        var result = new LinkedHashMap<>(row);
        result.put("image_url", "/api/payment-evidences/" + row.get("id") + "/image");
        return result;
    }
}
