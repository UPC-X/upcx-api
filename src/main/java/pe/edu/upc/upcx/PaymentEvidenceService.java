package pe.edu.upc.upcx;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
class PaymentEvidenceService {
    private final Marketplace market;
    private final JdbcClient db;
    private final ImageService images;
    PaymentEvidenceService(Marketplace market, JdbcClient db, ImageService images) {
        this.market = market; this.db = db; this.images = images;
    }

    @Transactional
    public Map<String,Object> upload(UUID user, UUID conversationId, MultipartFile file) {
        var conversation = market.conversation(user, conversationId);
        // Match Marketplace.transition lock order so cancellation and upload cannot race.
        var listing = market.row("SELECT * FROM listings WHERE id=? FOR UPDATE", conversation.get("listing_id"));
        var deal = db.sql("SELECT * FROM deals WHERE conversation_id=? FOR UPDATE").param(conversationId)
            .query().listOfRows().stream().findFirst()
            .orElseThrow(() -> ApiErrors.conflict("Primero ambos deben aceptar un acuerdo."));
        if (!"agreed".equals(deal.get("status"))) throw ApiErrors.conflict("El comprobante se adjunta durante un acuerdo aceptado.");
        if (!deal.get("id").equals(listing.get("reserved_deal_id"))) throw ApiErrors.conflict("El aviso ya no está reservado para este acuerdo.");
        var image = images.save(user, file, "payment_evidence");
        var id = UUID.randomUUID();
        db.sql("INSERT INTO payment_evidences(id,conversation_id,deal_id,author_id,image_id,image_purpose) VALUES (?,?,?,?,?,'payment_evidence')")
            .params(id, conversationId, deal.get("id"), user, image.id()).update();
        market.activity(conversationId);
        return metadata(id);
    }

    List<Map<String,Object>> list(UUID user, UUID conversationId) {
        market.conversation(user, conversationId);
        return db.sql("SELECT id,conversation_id,deal_id,author_id,image_id,created_at FROM payment_evidences WHERE conversation_id=? ORDER BY created_at,id")
            .param(conversationId).query().listOfRows().stream().map(PaymentEvidenceService::withImageUrl).toList();
    }

    MediaStorage.StoredObject content(UUID user, UUID id) {
        var evidence = metadata(id);
        market.conversation(user, (UUID) evidence.get("conversation_id"));
        return images.content(images.find((UUID) evidence.get("image_id"), "payment_evidence"));
    }

    private Map<String,Object> metadata(UUID id) {
        var row = db.sql("SELECT id,conversation_id,deal_id,author_id,image_id,created_at FROM payment_evidences WHERE id=?")
            .param(id).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró el comprobante."));
        return withImageUrl(row);
    }

    private static Map<String,Object> withImageUrl(Map<String,Object> row) {
        var result = new java.util.LinkedHashMap<>(row);
        result.put("image_url", "/api/payment-evidences/" + row.get("id") + "/image");
        return result;
    }
}
