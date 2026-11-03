package pe.edu.upc.upcx.media.infrastructure.persistence.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.media.domain.model.aggregates.Image;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class ImageRepository {
    private final JdbcClient db;

    public ImageRepository(JdbcClient db) { this.db = db; }

    public void insert(Image image) {
        // A short shared owner lock serializes the insert with account anonymization. The upload itself holds no lock.
        int inserted = db.sql("""
            WITH owner AS MATERIALIZED (SELECT id FROM students WHERE id=? AND verified AND deleted_at IS NULL FOR SHARE)
            INSERT INTO images(id,owner_id,content_type,object_key,purpose) SELECT ?,owner.id,?,?,? FROM owner
            """).params(image.ownerId(), image.id(), image.contentType(), image.objectKey(), image.purpose().value()).update();
        if (inserted != 1) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "auth.session_required");
    }

    public Optional<Image> findById(UUID id) {
        return db.sql("SELECT id,owner_id,object_key,purpose,content_type FROM images WHERE id=?").param(id).query(ImageRepository::image).optional();
    }

    public Optional<Image> findForUpdate(UUID id) {
        return db.sql("SELECT id,owner_id,object_key,purpose,content_type FROM images WHERE id=? FOR UPDATE").param(id).query(ImageRepository::image).optional();
    }

    public Optional<Image> findByIdAndPurpose(UUID id, ImagePurpose purpose) {
        return db.sql("SELECT id,owner_id,object_key,purpose,content_type FROM images WHERE id=? AND purpose=?")
            .params(id, purpose.value()).query(ImageRepository::image).optional();
    }

    public List<String> listingPhotoKeysOf(UUID owner) {
        return db.sql("SELECT object_key FROM images WHERE owner_id=? AND purpose='listing'").param(owner).query(String.class).list();
    }

    public List<UUID> orphanCandidates() {
        return db.sql("""
            SELECT i.id FROM images i WHERE i.purpose='listing' AND i.created_at < now() - interval '24 hours'
              AND NOT EXISTS (SELECT 1 FROM listing_images li WHERE li.image_id=i.id)
              AND NOT EXISTS (SELECT 1 FROM listings l WHERE l.image_id=i.id)
            ORDER BY i.created_at, i.id LIMIT 100
            """).query(UUID.class).list();
    }

    public boolean deleteIfOrphan(UUID id) {
        return db.sql("""
            DELETE FROM images i WHERE i.id=? AND i.purpose='listing' AND i.created_at < now() - interval '24 hours'
              AND NOT EXISTS (SELECT 1 FROM listing_images li WHERE li.image_id=i.id)
              AND NOT EXISTS (SELECT 1 FROM listings l WHERE l.image_id=i.id)
            """).param(id).update() == 1;
    }

    private static Image image(ResultSet rs, int row) throws SQLException {
        return new Image(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("object_key"),
            ImagePurpose.of(rs.getString("purpose")), rs.getString("content_type"));
    }
}
