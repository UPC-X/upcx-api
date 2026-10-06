package pe.edu.upc.upcx;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/images")
class ImageController {
    private final AuthService auth;
    private final ImageService images;
    ImageController(AuthService auth, ImageService images) { this.auth = auth; this.images = images; }
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object upload(HttpServletRequest req, @RequestParam("file") MultipartFile file) {
        var image = images.listing(auth.current(req).id(), file);
        return Map.of("id", image.id(), "url", "/api/images/" + image.id());
    }
    @GetMapping("/{id}") ResponseEntity<InputStreamResource> image(@PathVariable UUID id) {
        return response(images.content(images.find(id, "listing")), false);
    }

    static ResponseEntity<InputStreamResource> response(MediaStorage.StoredObject object, boolean privateContent) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).contentLength(object.length())
            .header("Cache-Control", privateContent ? "no-store" : "public, max-age=86400")
            .header("X-Content-Type-Options", "nosniff")
            .body(new InputStreamResource(object.stream()));
    }
}
