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

@Repository
public class ImageRepository {
    private final JdbcClient db;

    public ImageRepository(JdbcClient db) { this.db = db; }

    public void insert(Image image) {
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key,purpose) VALUES (?,?,'image/png',?,?)")
            .params(image.id(), image.ownerId(), image.objectKey(), image.purpose().value()).update();
    }

    public Optional<Image> findById(UUID id) {
        return db.sql("SELECT id,owner_id,object_key,purpose FROM images WHERE id=?").param(id).query(ImageRepository::image).optional();
    }

    public Optional<Image> findByIdAndPurpose(UUID id, ImagePurpose purpose) {
        return db.sql("SELECT id,owner_id,object_key,purpose FROM images WHERE id=? AND purpose=?")
            .params(id, purpose.value()).query(ImageRepository::image).optional();
    }

    public List<String> listingPhotoKeysOf(UUID owner) {
        return db.sql("SELECT object_key FROM images WHERE owner_id=? AND purpose='listing'").param(owner).query(String.class).list();
    }

    private static Image image(ResultSet rs, int row) throws SQLException {
        return new Image(rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("object_key"),
            ImagePurpose.of(rs.getString("purpose")));
    }
}
