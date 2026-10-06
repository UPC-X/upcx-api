package pe.edu.upc.upcx;

import jakarta.servlet.http.HttpServletRequest;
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

@RestController
@RequestMapping("/api")
class PaymentEvidenceController {
    private final AuthService auth;
    private final PaymentEvidenceService evidence;
    PaymentEvidenceController(AuthService auth, PaymentEvidenceService evidence) { this.auth = auth; this.evidence = evidence; }

    @PostMapping(value="/conversations/{id}/payment-evidences", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> upload(HttpServletRequest req, @PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(evidence.upload(auth.current(req).id(), id, file));
    }

    @GetMapping("/conversations/{id}/payment-evidences")
    ResponseEntity<?> list(HttpServletRequest req, @PathVariable UUID id) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(evidence.list(auth.current(req).id(), id));
    }

    @GetMapping("/payment-evidences/{id}/image")
    ResponseEntity<InputStreamResource> image(HttpServletRequest req, @PathVariable UUID id) {
        return ImageController.response(evidence.content(auth.current(req).id(), id), true);
    }
}
