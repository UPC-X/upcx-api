package pe.edu.upc.upcx.media.application.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.media.domain.model.aggregates.VoiceNote;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.VoiceNoteRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.MediaStorage;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Voice notes for conversations. The bytes must be one of the containers phones and browsers record speech in (MP4
 * with AAC, WebM or Ogg) and are stored under a private key before the message's transaction; the row is written
 * inside it, and a rollback removes the object again.
 */
@Service
public class VoiceNoteService {
    private static final Logger log = LoggerFactory.getLogger(VoiceNoteService.class);
    private final VoiceNoteRepository notes;
    private final MediaStorage storage;

    public VoiceNoteService(VoiceNoteRepository notes, MediaStorage storage) { this.notes = notes; this.storage = storage; }

    public VoiceNote prepare(UUID owner, MultipartFile file, int durationMs) {
        if (file == null || file.isEmpty() || file.getSize() > VoiceNote.MAX_BYTES) throw DomainException.invalid("voice.size_invalid");
        byte[] bytes;
        // Bounded before allocation, whatever size the multipart part declares.
        try (var input = file.getInputStream()) { bytes = input.readNBytes(VoiceNote.MAX_BYTES + 1); }
        catch (IOException e) { throw DomainException.invalid("voice.size_invalid"); }
        if (bytes.length == 0 || bytes.length > VoiceNote.MAX_BYTES) throw DomainException.invalid("voice.size_invalid");
        var type = containerOf(bytes);
        if (type == null) throw DomainException.invalid("voice.format_invalid");
        var note = VoiceNote.record(owner, type, durationMs, bytes.length);
        Path temporary = null;
        try {
            temporary = Files.createTempFile("upcx-voice-", ".bin");
            Files.write(temporary, bytes);
            storage.put(note.objectKey(), temporary, type);
            return note;
        } catch (IOException e) { discard(note); throw unavailable(e); }
        catch (RuntimeException e) { discard(note); throw e; }
        finally { deleteQuietly(temporary); }
    }

    /** Insert in the caller's transaction; a failed commit also removes the stored object. */
    public VoiceNote attach(VoiceNote note) {
        notes.insert(note);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) { if (status == STATUS_ROLLED_BACK) discard(note); }
            });
        }
        return note;
    }

    public void discard(VoiceNote note) {
        try { storage.delete(note.objectKey()); }
        catch (IOException | RuntimeException e) { log.warn("No se pudo eliminar el objeto de una nota de voz revertida."); }
    }

    public MediaStorage.StoredObject content(UUID id) {
        var note = notes.find(id).orElseThrow(() -> DomainException.notFound("voice.not_found"));
        try {
            var object = storage.get(note.objectKey());
            return new MediaStorage.StoredObject(object.stream(), object.length(), note.contentType());
        } catch (NoSuchFileException e) { throw DomainException.notFound("voice.not_found"); }
        catch (IOException e) { throw unavailable(e); }
    }

    /** The container named by the first bytes, or null when they are not audio this service accepts. */
    static String containerOf(byte[] b) {
        if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') return "audio/mp4";
        if (b.length >= 4 && (b[0] & 0xff) == 0x1A && (b[1] & 0xff) == 0x45 && (b[2] & 0xff) == 0xDF && (b[3] & 0xff) == 0xA3) return "audio/webm";
        if (b.length >= 4 && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S') return "audio/ogg";
        return null;
    }

    private static void deleteQuietly(Path path) {
        if (path == null) return;
        try { Files.deleteIfExists(path); } catch (IOException e) { log.warn("No se pudo borrar un archivo temporal de una nota de voz."); }
    }

    private static ResponseStatusException unavailable(Exception cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "storage.unavailable", cause);
    }
}
