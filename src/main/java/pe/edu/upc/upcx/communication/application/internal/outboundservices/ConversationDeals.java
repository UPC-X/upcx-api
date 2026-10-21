package pe.edu.upc.upcx.communication.application.internal.outboundservices;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The deal negotiated in a conversation and its reviews belong to the transactions context. */
public interface ConversationDeals {
    /** The deal as stored, or {@code null} while nobody has proposed one. */
    Map<String,Object> currentDeal(UUID conversationId);

    List<Map<String,Object>> reviews(UUID conversationId);
}
