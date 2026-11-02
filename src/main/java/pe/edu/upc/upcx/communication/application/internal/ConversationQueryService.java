package pe.edu.upc.upcx.communication.application.internal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.communication.application.internal.outboundservices.ConversationDeals;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.ConversationQueryRepository;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.ConversationQueryRepository.InboxPage;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.StudentBlockRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

@Service
public class ConversationQueryService {
    private final ConversationQueryRepository conversations;
    private final ConversationDeals deals;
    private final StudentBlockRepository blocks;

    public ConversationQueryService(ConversationQueryRepository conversations, ConversationDeals deals, StudentBlockRepository blocks) {
        this.conversations = conversations; this.deals = deals; this.blocks = blocks;
    }

    public Map<String,Object> opened(UUID listingId, UUID buyerId) { return conversations.byListingAndBuyer(listingId, buyerId); }

    public List<Map<String,Object>> inbox(UUID student, Pagination page) { return conversations.inbox(student, page); }
    public InboxPage inboxPage(UUID student, UUID listingId, boolean unread, Pagination page) {
        return conversations.inboxPage(student, listingId, unread, page);
    }

    public List<Map<String,Object>> messages(UUID student, UUID id, UUID after, Pagination page) {
        requireParticipant(student, id);
        return conversations.messagesAfter(id, after, page);
    }

    /**
     * Everything a participant sees in a conversation: the listing, the messages and every deal, newest first. The
     * newest one is the current deal, shown with its reviews as {@code deal} and {@code reviews}.
     */
    public Map<String,Object> detail(UUID student, UUID id) {
        return detail(student, id, true);
    }

    public Map<String,Object> detail(UUID student, UUID id, boolean includeMessages) {
        var header = requireParticipant(student, id);
        var detail = new HashMap<>(header);
        var other = (UUID) (student.equals(header.get("buyer_id")) ? header.get("seller_id") : header.get("buyer_id"));
        detail.put("contact_closed", blocks.contactClosedBetween(student, other));
        detail.put("blocked_by_me", blocks.has(student, other));
        detail.put("messages", includeMessages ? conversations.recentMessages(id) : List.of());
        var history = deals.deals(id);
        var current = history.isEmpty() ? null : history.get(0);
        detail.put("deal", current);
        detail.put("reviews", current == null ? List.of() : current.get("reviews"));
        detail.put("deal_history", history);
        return detail;
    }

    private Map<String,Object> requireParticipant(UUID student, UUID id) {
        var header = conversations.header(id);
        if (!student.equals(header.get("buyer_id")) && !student.equals(header.get("seller_id"))) throw DomainException.forbidden("access.not_yours");
        return header;
    }
}
