package pe.edu.upc.upcx.transactions.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.interfaces.rest.ImageResponses;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceCommandService;
import pe.edu.upc.upcx.transactions.application.internal.PaymentEvidenceQueryService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.PaymentDetails;
import pe.edu.upc.upcx.transactions.interfaces.rest.resources.EvidenceDisputeResource;

/** Receipts are private: every response asks not to be cached. */
@RestController
@RequestMapping("/api")
public class PaymentEvidenceController {
    private final IamContextFacade iam;
    private final PaymentEvidenceCommandService commands;
    private final PaymentEvidenceQueryService queries;
    private final StudentRateLimiter limits;

    public PaymentEvidenceController(IamContextFacade iam, PaymentEvidenceCommandService commands, PaymentEvidenceQueryService queries, StudentRateLimiter limits) {
        this.iam = iam; this.commands = commands; this.queries = queries;
        this.limits = limits;
    }

    /** The declared method, amount and reference arrive as text fields next to the file and are checked before it is stored. */
    @PostMapping(value="/conversations/{id}/payment-evidences", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> upload(HttpServletRequest req, @PathVariable UUID id, @RequestParam("file") MultipartFile file,
        @RequestParam(required=false) String method, @RequestParam(required=false) String amount, @RequestParam(required=false) String reference,
        @RequestParam(required=false) UUID dealId, @RequestParam(required=false) UUID replacesId) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.EVIDENCE);
        var evidence = commands.upload(student, id, dealId, replacesId, PaymentDetails.of(method, amount, reference), file);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(queries.metadata(evidence));
    }

    @PostMapping("/payment-evidences/{id}/received")
    ResponseEntity<?> received(HttpServletRequest req, @PathVariable UUID id) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.EVIDENCE);
        commands.review(student, id, true, null);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(queries.metadata(id));
    }

    @PostMapping("/payment-evidences/{id}/disputed")
    ResponseEntity<?> disputed(HttpServletRequest req, @PathVariable UUID id, @Valid @RequestBody(required=false) EvidenceDisputeResource resource) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.EVIDENCE);
        commands.review(student, id, false, resource == null ? null : resource.note());
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(queries.metadata(id));
    }

    @GetMapping("/conversations/{id}/payment-evidences")
    ResponseEntity<?> list(HttpServletRequest req, @PathVariable UUID id) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(queries.list(iam.currentStudentId(req), id));
    }

    @GetMapping("/payment-evidences/{id}/image")
    ResponseEntity<InputStreamResource> image(HttpServletRequest req, @PathVariable UUID id) {
        var receipt = queries.content(iam.currentStudentId(req), id);
        return ImageResponses.image(receipt.stream(), receipt.length(), receipt.contentType(), true);
    }
}
