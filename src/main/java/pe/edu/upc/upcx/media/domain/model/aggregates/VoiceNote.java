package pe.edu.upc.upcx.media.domain.model.aggregates;

import java.util.UUID;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * A voice note recorded for a conversation. Its bytes live under a private key and only the two students of that
 * conversation hear it. The container type is detected from the bytes, never taken from the upload.
 */
public record VoiceNote(UUID id, UUID ownerId, String contentType, int durationMs, int byteSize) {
    /** About two minutes of the AAC a phone records for speech, with room to spare. */
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    public static final int MIN_DURATION_MS = 500;
    public static final int MAX_DURATION_MS = 120_000;

    public static VoiceNote record(UUID ownerId, String contentType, int durationMs, int byteSize) {
        if (durationMs < MIN_DURATION_MS || durationMs > MAX_DURATION_MS) throw DomainException.invalid("voice.duration_invalid");
        return new VoiceNote(UUID.randomUUID(), ownerId, contentType, durationMs, byteSize);
    }

    public String objectKey() { return "voice/" + id; }
}
