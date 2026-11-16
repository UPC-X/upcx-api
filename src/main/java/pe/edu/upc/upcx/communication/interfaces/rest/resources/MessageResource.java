package pe.edu.upc.upcx.communication.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Text for a conversation; {@code replyTo} names the message of the same conversation it answers. */
public record MessageResource(@NotBlank @Size(max=2000) String content, UUID clientId, UUID replyTo) {}
