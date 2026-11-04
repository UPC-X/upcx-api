package pe.edu.upc.upcx.media.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.domain.model.valueobjects.ImagePurpose;
import pe.edu.upc.upcx.shared.interfaces.rest.ImageResponses;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@RestController
@RequestMapping("/api/images")
public class ImageController {
    private final IamContextFacade iam;
    private final ImageService images;
    private final StudentRateLimiter limits;

    @Autowired
    public ImageController(IamContextFacade iam, ImageService images, StudentRateLimiter limits) { this.iam = iam; this.images = images; this.limits = limits; }
    public ImageController(IamContextFacade iam, ImageService images) { this(iam, images, null); }

    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object upload(HttpServletRequest req, @RequestParam("file") MultipartFile file, @RequestParam(value="thumb", required=false) MultipartFile thumb) {
        var student = iam.currentStudentId(req);
        if (limits != null) limits.require(student, Category.IMAGES);
        var image = images.listing(student, file, thumb);
        return Map.of("id", image.id(), "url", "/api/images/" + image.id());
    }

    @GetMapping("/{id}") ResponseEntity<?> image(@PathVariable UUID id, @RequestParam(defaultValue="full") String variant) {
        if (!variant.equals("full") && !variant.equals("thumb")) throw DomainException.invalid("image.format_invalid");
        boolean thumbnail = variant.equals("thumb");
        // Installed clients stop spending CPU and egress here. An id always names the same object, so the redirect can be cached.
        var url = images.publicUrl(id, thumbnail);
        if (url.isPresent()) return ResponseEntity.status(302).location(url.get()).header("Cache-Control", "public, max-age=86400").build();
        var photo = images.content(images.find(id, ImagePurpose.LISTING), thumbnail);
        return ImageResponses.image(photo.stream(), photo.length(), photo.contentType(), false);
    }
}
