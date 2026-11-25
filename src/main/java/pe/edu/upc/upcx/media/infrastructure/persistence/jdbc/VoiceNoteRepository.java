package pe.edu.upc.upcx.media.infrastructure.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.media.domain.model.aggregates.VoiceNote;

@Repository
public class VoiceNoteRepository {
    private final JdbcClient db;

    public VoiceNoteRepository(JdbcClient db) { this.db = db; }

    public void insert(VoiceNote note) {
        db.sql("INSERT INTO voice_notes(id,owner_id,content_type,duration_ms,byte_size) VALUES (?,?,?,?,?)")
            .params(note.id(), note.ownerId(), note.contentType(), note.durationMs(), note.byteSize()).update();
    }

    public Optional<VoiceNote> find(UUID id) {
        return db.sql("SELECT id,owner_id,content_type,duration_ms,byte_size FROM voice_notes WHERE id=?")
            .param(id).query(VoiceNote.class).optional();
    }
}
