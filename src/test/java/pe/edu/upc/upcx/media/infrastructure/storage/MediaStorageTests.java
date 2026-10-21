package pe.edu.upc.upcx.media.infrastructure.storage;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import pe.edu.upc.upcx.testing.SyntheticImages;

class MediaStorageTests {
    @TempDir Path temporary;

    @Test void localFilesSurviveStorageRestartIncludingLegacyV1Keys() throws Exception {
        var root = temporary.resolve("uploads");
        var source = temporary.resolve("source.png");
        byte[] data = SyntheticImages.encoded("png"); Files.write(source, data);
        var key = UUID.randomUUID() + ".png";
        new LocalMediaStorage(root.toString()).put(key, source);
        var restarted = new LocalMediaStorage(root.toString());
        try (var object = restarted.get(key)) {
            assertEquals(data.length, object.length());
            assertArrayEquals(data, object.stream().readAllBytes());
        }
        assertThrows(IllegalArgumentException.class, () -> restarted.get("../outside.png"));
        restarted.delete(key);
        assertThrows(NoSuchFileException.class, () -> restarted.get(key));
    }

    @Test void r2SelectedContextDoesNotCreateLocalUploadDirectory() {
        var forbiddenDirectory = temporary.resolve("must-not-be-created");
        new ApplicationContextRunner().withUserConfiguration(LocalMediaStorage.class, R2MediaStorage.class)
            .withPropertyValues("upcx.media-storage=r2", "upcx.upload-dir="+forbiddenDirectory,
                "upcx.r2.endpoint=https://synthetic.r2.cloudflarestorage.com", "upcx.r2.bucket=synthetic-media",
                "upcx.r2.access-key-id=synthetic-key", "upcx.r2.secret-access-key=synthetic-secret")
            .run(context -> {
                assertNull(context.getStartupFailure());
                assertInstanceOf(R2MediaStorage.class, context.getBean(MediaStorage.class));
                assertFalse(Files.exists(forbiddenDirectory));
            });
    }

    @Test void actualS3SdkPutGetAndDeleteUseSignedPathStyleRequestsWithoutChunkedUpload() throws Exception {
        var objects = new ConcurrentHashMap<String, byte[]>();
        var authorization = new AtomicReference<String>();
        var contentEncoding = new AtomicReference<String>();
        var transferEncoding = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String key = exchange.getRequestURI().getPath();
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                switch (exchange.getRequestMethod()) {
                    case "PUT" -> {
                        contentEncoding.set(exchange.getRequestHeaders().getFirst("Content-Encoding"));
                        transferEncoding.set(exchange.getRequestHeaders().getFirst("Transfer-Encoding"));
                        objects.put(key, exchange.getRequestBody().readAllBytes());
                        exchange.getResponseHeaders().add("ETag", "\"synthetic-etag\"");
                        exchange.sendResponseHeaders(200, -1);
                    }
                    case "GET" -> {
                        var body = objects.get(key);
                        if (body == null) {
                            body = "<Error><Code>NoSuchKey</Code><Message>Missing</Message></Error>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            exchange.getResponseHeaders().add("Content-Type", "application/xml");
                            exchange.sendResponseHeaders(404, body.length);
                        } else {
                            exchange.getResponseHeaders().add("Content-Type", "image/png");
                            exchange.sendResponseHeaders(200, body.length);
                        }
                        exchange.getResponseBody().write(body);
                    }
                    case "DELETE" -> { objects.remove(key); exchange.sendResponseHeaders(204, -1); }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            }
        });
        server.start();
        var storage = new R2MediaStorage("http://127.0.0.1:"+server.getAddress().getPort(), "synthetic-media", "synthetic-key", "synthetic-secret");
        try {
            byte[] data = SyntheticImages.encoded("png");
            var source = temporary.resolve("source.png"); Files.write(source, data);
            var key = "payment_evidence/"+UUID.randomUUID()+".png";
            storage.put(key, source);
            assertArrayEquals(data, objects.get("/synthetic-media/"+key));
            assertNull(contentEncoding.get());
            assertNull(transferEncoding.get());
            assertTrue(authorization.get().contains("Credential=synthetic-key/"));
            assertTrue(authorization.get().contains("/auto/s3/aws4_request"));
            try (var object = storage.get(key)) {
                assertEquals(data.length, object.length());
                assertArrayEquals(data, object.stream().readAllBytes());
            }
            storage.delete(key);
            assertThrows(NoSuchFileException.class, () -> storage.get(key));
            assertEquals(Map.of(), objects);
        } finally { storage.close(); server.stop(0); }
    }
}
