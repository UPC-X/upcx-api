package pe.edu.upc.upcx.communication.interfaces.acl;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.ConversationRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Deals are negotiated inside conversations: only their participants act on them, and every step counts as activity. */
@Service
public class CommunicationContextFacade {
    private final ConversationCommandService commands;
    private final ConversationQueryService queries;
    private final ConversationRepository conversations;

    public CommunicationContextFacade(ConversationCommandService commands, ConversationQueryService queries, ConversationRepository conversations) {
        this.commands = commands; this.queries = queries; this.conversations = conversations;
    }

    /** The conversation if the student takes part in it: 404 when it does not exist, 403 when it is someone else's. */
    public ConversationParticipants participants(UUID student, UUID conversationId) {
        var c = commands.participant(student, conversationId);
        return new ConversationParticipants(c.id(), c.listingId(), c.buyerId(), c.sellerId());
    }

    /** The conversation's participants for a step the system takes on its own, with no student to check: 404 when it does not exist. */
    public ConversationParticipants participantsOf(UUID conversationId) {
        var c = conversations.findById(conversationId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        return new ConversationParticipants(c.id(), c.listingId(), c.buyerId(), c.sellerId());
    }

    public void recordActivity(UUID conversationId) { conversations.recordActivity(conversationId); }

    public Map<String,Object> detail(UUID student, UUID conversationId) { return queries.detail(student, conversationId); }
}
