package pe.edu.upc.upcx.media.infrastructure.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

public interface MediaStorage {
    void put(String key, Path source) throws IOException;
    StoredObject get(String key) throws IOException;
    void delete(String key) throws IOException;

    record StoredObject(InputStream stream, long length) implements AutoCloseable {
        @Override public void close() throws IOException { stream.close(); }
    }
}
