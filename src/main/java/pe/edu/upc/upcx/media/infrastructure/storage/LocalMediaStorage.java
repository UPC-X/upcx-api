package pe.edu.upc.upcx.media.infrastructure.storage;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="upcx.media-storage", havingValue="local", matchIfMissing=true)
public class LocalMediaStorage implements MediaStorage {
    private final Path root;

    public LocalMediaStorage(@Value("${upcx.upload-dir:uploads}") String directory) throws IOException {
        root = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    private Path path(String key) {
        var result = root.resolve(key).normalize();
        if (!result.startsWith(root) || result.equals(root)) throw new IllegalArgumentException("Invalid media object key");
        return result;
    }

    @Override public void put(String key, Path source) throws IOException {
        var target = path(key);
        Files.createDirectories(target.getParent());
        var temporary = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
        try {
            Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override public StoredObject get(String key) throws IOException {
        var file = path(key);
        long length = Files.size(file);
        return new StoredObject(Files.newInputStream(file), length);
    }

    @Override public void delete(String key) throws IOException { Files.deleteIfExists(path(key)); }
}
