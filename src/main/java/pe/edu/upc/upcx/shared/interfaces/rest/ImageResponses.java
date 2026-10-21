package pe.edu.upc.upcx.shared.interfaces.rest;

import java.io.InputStream;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Every stored image is a normalized PNG. Public photos may be cached; receipts never are. */
public final class ImageResponses {
    private ImageResponses() {}

    public static ResponseEntity<InputStreamResource> png(InputStream stream, long length, boolean privateContent) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).contentLength(length)
            .header("Cache-Control", privateContent ? "no-store" : "public, max-age=86400")
            .header("X-Content-Type-Options", "nosniff")
            .body(new InputStreamResource(stream));
    }
}
