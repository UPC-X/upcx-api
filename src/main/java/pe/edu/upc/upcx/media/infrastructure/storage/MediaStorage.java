package pe.edu.upc.upcx.media.infrastructure.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.net.URI;
import java.util.Optional;

public interface MediaStorage {
    void put(String key, Path source) throws IOException;
    default void put(String key, Path source, String contentType) throws IOException { put(key, source); }
    StoredObject get(String key) throws IOException;
    void delete(String key) throws IOException;
    default Optional<URI> publicUrl(String key) { return Optional.empty(); }
    default void purge(String key) throws IOException {}

    record StoredObject(InputStream stream, long length, String contentType) implements AutoCloseable {
        public StoredObject(InputStream stream, long length) { this(stream, length, "image/png"); }
        @Override public void close() throws IOException { stream.close(); }
    }
}
