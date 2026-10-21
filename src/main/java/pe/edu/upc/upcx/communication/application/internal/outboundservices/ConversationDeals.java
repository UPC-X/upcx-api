package pe.edu.upc.upcx.communication.application.internal.outboundservices;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The deals negotiated in a conversation, their steps and their reviews belong to the transactions context. */
public interface ConversationDeals {
    /** Every deal of the conversation as stored, newest first, each with its {@code events} and {@code reviews}. */
    List<Map<String,Object>> deals(UUID conversationId);
}
