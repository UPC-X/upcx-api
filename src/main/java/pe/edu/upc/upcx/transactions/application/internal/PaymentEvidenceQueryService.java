package pe.edu.upc.upcx.transactions.application.internal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.media.interfaces.acl.ImageContent;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.PaymentEvidenceRepository;

/** Receipts are visible only to the two participants of their conversation. */
@Service
public class PaymentEvidenceQueryService {
    private final CommunicationContextFacade communication;
    private final MediaContextFacade media;
    private final PaymentEvidenceRepository evidences;

    public PaymentEvidenceQueryService(CommunicationContextFacade communication, MediaContextFacade media, PaymentEvidenceRepository evidences) {
        this.communication = communication; this.media = media; this.evidences = evidences;
    }

    public Map<String,Object> metadata(UUID id) { return evidences.metadata(id); }

    public List<Map<String,Object>> list(UUID student, UUID conversationId) {
        communication.participants(student, conversationId);
        return evidences.byConversation(conversationId);
    }

    public ImageContent content(UUID student, UUID id) {
        var evidence = evidences.metadata(id);
        communication.participants(student, (UUID) evidence.get("conversation_id"));
        return media.paymentEvidence((UUID) evidence.get("image_id"));
    }
}
