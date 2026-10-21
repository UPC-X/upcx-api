package pe.edu.upc.upcx.media.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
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

@RestController
@RequestMapping("/api/images")
public class ImageController {
    private final IamContextFacade iam;
    private final ImageService images;

    public ImageController(IamContextFacade iam, ImageService images) { this.iam = iam; this.images = images; }

    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object upload(HttpServletRequest req, @RequestParam("file") MultipartFile file) {
        var image = images.listing(iam.currentStudentId(req), file);
        return Map.of("id", image.id(), "url", "/api/images/" + image.id());
    }

    @GetMapping("/{id}") ResponseEntity<InputStreamResource> image(@PathVariable UUID id) {
        var photo = images.content(images.find(id, ImagePurpose.LISTING));
        return ImageResponses.png(photo.stream(), photo.length(), false);
    }
}
