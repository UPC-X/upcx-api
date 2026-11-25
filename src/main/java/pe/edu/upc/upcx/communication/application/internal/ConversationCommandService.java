package pe.edu.upc.upcx.communication.application.internal;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.media.interfaces.acl.MediaContextFacade;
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
    private final MediaContextFacade media;
    private final TransactionTemplate transactions;

    @Autowired
    public ConversationCommandService(ConversationRepository conversations, MarketplaceContextFacade marketplace, StudentBlockService blocks,
                                      MediaContextFacade media, PlatformTransactionManager manager) {
        this.conversations = conversations; this.marketplace = marketplace; this.blocks = blocks; this.media = media;
        this.transactions = manager == null ? null : new TransactionTemplate(manager);
    }

    public ConversationCommandService(ConversationRepository conversations, MarketplaceContextFacade marketplace, StudentBlockService blocks) {
        this(conversations, marketplace, blocks, null, null);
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
        return post(sender, conversationId, content, clientId, null);
    }

    /** {@code replyTo}, if given, names the message of this conversation the new one answers. */
    @Transactional
    public UUID post(UUID sender, UUID conversationId, String content, UUID clientId, UUID replyTo) {
        var conversation = lockedParticipant(sender, conversationId);
        var previous = delivered(conversationId, sender, clientId);
        if (previous != null) {
            if (previous.imageId() != null || previous.voiceNoteId() != null || !previous.content().equals(content.strip()))
                throw DomainException.conflict("message.client_id_reused");
            return previous.id();
        }
        // After the retry check: a message delivered before the block still answers its own retry.
        blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
        requireReplyTarget(conversationId, replyTo);
        var message = Message.reply(conversationId, sender, content, clientId, replyTo);
        conversations.insert(message);
        conversations.recordActivity(conversationId);
        return message.id();
    }

    /**
     * A photo sent to the conversation, with an optional caption. The image is stored before the transaction that
     * writes the message, and removed again if that transaction does not commit.
     */
    public UUID postPhoto(UUID sender, UUID conversationId, MultipartFile file, String caption, UUID clientId, UUID replyTo) {
        if (caption != null && caption.strip().length() > 2000) throw DomainException.invalid("request.invalid_fields");
        // Reject a closed or foreign conversation, and answer a retry, before writing storage.
        var retried = inTransaction(() -> {
            var conversation = lockedParticipant(sender, conversationId);
            var previous = delivered(conversationId, sender, clientId);
            if (previous != null) return requirePhotoRetry(previous);
            blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
            requireReplyTarget(conversationId, replyTo);
            return null;
        });
        if (retried != null) return retried;
        var prepared = media.prepareChatPhoto(sender, file);
        try {
            return inTransaction(() -> {
                var conversation = lockedParticipant(sender, conversationId);
                var previous = delivered(conversationId, sender, clientId);
                if (previous != null) { media.discard(prepared); return requirePhotoRetry(previous); }
                blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
                requireReplyTarget(conversationId, replyTo);
                var message = Message.photo(conversationId, sender, media.attach(prepared), caption, clientId, replyTo);
                conversations.insert(message);
                conversations.recordActivity(conversationId);
                return message.id();
            });
        } catch (RuntimeException e) { media.discard(prepared); throw e; }
    }

    /**
     * A voice note sent to the conversation. Like a photo, it is stored before the transaction that writes the message
     * and removed again if that transaction does not commit; its retry answers with the same message.
     */
    public UUID postVoice(UUID sender, UUID conversationId, MultipartFile file, int durationMs, UUID clientId, UUID replyTo) {
        var retried = inTransaction(() -> {
            var conversation = lockedParticipant(sender, conversationId);
            var previous = delivered(conversationId, sender, clientId);
            if (previous != null) return requireVoiceRetry(previous);
            blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
            requireReplyTarget(conversationId, replyTo);
            return null;
        });
        if (retried != null) return retried;
        var prepared = media.prepareVoiceNote(sender, file, durationMs);
        try {
            return inTransaction(() -> {
                var conversation = lockedParticipant(sender, conversationId);
                var previous = delivered(conversationId, sender, clientId);
                if (previous != null) { media.discard(prepared); return requireVoiceRetry(previous); }
                blocks.requireContactOpen(conversation.buyerId(), conversation.sellerId());
                requireReplyTarget(conversationId, replyTo);
                var message = Message.voice(conversationId, sender, media.attach(prepared), clientId, replyTo);
                conversations.insert(message);
                conversations.recordActivity(conversationId);
                return message.id();
            });
        } catch (RuntimeException e) { media.discard(prepared); throw e; }
    }

    /** The voice note of a message, for the two students of its conversation only. */
    public pe.edu.upc.upcx.media.interfaces.acl.AudioContent voice(UUID student, UUID messageId) {
        var voice = conversations.voice(messageId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        participant(student, voice.conversationId());
        return media.voiceNote(voice.voiceNoteId());
    }

    /** The photo of a message, for the two students of its conversation only. */
    public pe.edu.upc.upcx.media.interfaces.acl.ImageContent photo(UUID student, UUID messageId) {
        var photo = conversations.photo(messageId).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        participant(student, photo.conversationId());
        return media.chatPhoto(photo.imageId());
    }

    private Message delivered(UUID conversationId, UUID sender, UUID clientId) {
        return clientId == null ? null : conversations.delivery(conversationId, sender, clientId).orElse(null);
    }

    private static UUID requireVoiceRetry(Message previous) {
        if (previous.voiceNoteId() == null) throw DomainException.conflict("message.client_id_reused");
        return previous.id();
    }

    private static UUID requirePhotoRetry(Message previous) {
        if (previous.imageId() == null) throw DomainException.conflict("message.client_id_reused");
        return previous.id();
    }

    private void requireReplyTarget(UUID conversationId, UUID replyTo) {
        if (replyTo != null && !conversations.hasMessage(conversationId, replyTo)) throw DomainException.invalid("message.reply_invalid");
    }

    private <T> T inTransaction(Supplier<T> action) {
        return transactions == null ? action.get() : transactions.execute(status -> action.get());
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
