package pe.edu.upc.upcx.transactions.interfaces.acl;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.communication.application.internal.outboundservices.ConversationDeals;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealQueryRepository;

/** Gives the conversation detail its deal and reviews without communication depending on transactions. */
@Component
public class ConversationDealsAdapter implements ConversationDeals {
    private final DealQueryRepository deals;

    public ConversationDealsAdapter(DealQueryRepository deals) { this.deals = deals; }

    @Override public Map<String,Object> currentDeal(UUID conversationId) { return deals.byConversation(conversationId); }

    @Override public List<Map<String,Object>> reviews(UUID conversationId) { return deals.reviewsOf(conversationId); }
}
