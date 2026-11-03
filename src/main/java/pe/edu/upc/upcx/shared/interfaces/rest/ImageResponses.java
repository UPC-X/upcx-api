package pe.edu.upc.upcx.shared.interfaces.rest;

import java.io.InputStream;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Sanitized public photos may be cached; receipts never are. */
public final class ImageResponses {
    private ImageResponses() {}

    public static ResponseEntity<InputStreamResource> png(InputStream stream, long length, boolean privateContent) {
        return image(stream, length, "image/png", privateContent);
    }

    public static ResponseEntity<InputStreamResource> image(InputStream stream, long length, String contentType, boolean privateContent) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType)).contentLength(length)
            .header("Cache-Control", privateContent ? "no-store" : "public, max-age=31536000, immutable")
            .header("X-Content-Type-Options", "nosniff")
            .body(new InputStreamResource(stream));
    }
}
