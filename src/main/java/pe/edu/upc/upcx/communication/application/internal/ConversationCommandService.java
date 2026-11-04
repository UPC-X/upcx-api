package pe.edu.upc.upcx.communication.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.domain.model.aggregates.Conversation;
import pe.edu.upc.upcx.communication.domain.model.entities.Message;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.ConversationRepository;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@Service
public class ConversationCommandService {
    private final ConversationRepository conversations;
    private final MarketplaceContextFacade marketplace;
    private final StudentBlockService blocks;

    public ConversationCommandService(ConversationRepository conversations, MarketplaceContextFacade marketplace, StudentBlockService blocks) {
        this.conversations = conversations; this.marketplace = marketplace; this.blocks = blocks;
    }

    /** Opens the buyer's conversation with the seller, or keeps the one they already have. */
    @Transactional
    public void contact(UUID buyer, UUID listingId) {
        blocks.requireContactOpen(buyer, marketplace.requireOpenToBuyer(listingId, buyer));
        conversations.openIfAbsent(UUID.randomUUID(), listingId, buyer);
    }

    @Transactional
    public void post(UUID sender, UUID conversationId, String content) {
        post(sender, conversationId, content, null);
    }

    @Transactional
    public UUID post(UUID sender, UUID conversationId, String content, UUID clientId) {
        var conversation = lockedParticipant(sender, conversationId);
        if (clientId != null) {
            var previous = conversations.delivery(conversationId, sender, clientId);
            if (previous.isPresent()) {
                if (!previous.get().content().equals(content.strip())) throw DomainException.conflict("message.client_id_reused");
                return previous.get().id();
            }
        }
        // After the retry check: a message delivered before the block still answers its own retry.
        blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
        var message = Message.post(conversationId, sender, content, clientId);
        conversations.insert(message);
        conversations.recordActivity(conversationId);
        return message.id();
    }

    public java.util.Map<String,Object> deliveredMessage(UUID id) { return conversations.message(id); }

    @Transactional
    public void markRead(UUID student, UUID conversationId) {
        lockedParticipant(student, conversationId);
        conversations.markRead(conversationId, student);
    }

    public Conversation participant(UUID student, UUID conversationId) {
        var conversation = conversations.findById(conversationId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        conversation.ensureParticipant(student);
        return conversation;
    }

    private Conversation lockedParticipant(UUID student, UUID conversationId) {
        var conversation = conversations.findForUpdate(conversationId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        conversation.ensureParticipant(student);
        return conversation;
    }
}
