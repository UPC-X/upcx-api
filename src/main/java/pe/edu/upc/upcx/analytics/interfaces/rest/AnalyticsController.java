package pe.edu.upc.upcx.analytics.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.upcx.analytics.application.internal.AnalyticsService;
import pe.edu.upc.upcx.analytics.interfaces.rest.resources.AnalyticsConsentResource;
import pe.edu.upc.upcx.analytics.interfaces.rest.resources.AnalyticsEventsResource;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter;
import pe.edu.upc.upcx.shared.infrastructure.security.StudentRateLimiter.Category;

/** Participation in product measurement and the events the clients may report (US51, US52, TS07, TS08). */
@RestController
@RequestMapping("/api/me/analytics")
public class AnalyticsController {
    private final IamContextFacade iam;
    private final AnalyticsService analytics;
    private final StudentRateLimiter limits;

    public AnalyticsController(IamContextFacade iam, AnalyticsService analytics, StudentRateLimiter limits) {
        this.iam = iam; this.analytics = analytics; this.limits = limits;
    }

    @GetMapping Object state(HttpServletRequest req, HttpServletResponse res) {
        res.setHeader("Cache-Control", "no-store");
        return body(analytics.state(iam.currentStudentId(req)));
    }

    @PutMapping Object decide(HttpServletRequest req, HttpServletResponse res, @Valid @RequestBody AnalyticsConsentResource resource) {
        res.setHeader("Cache-Control", "no-store");
        return body(analytics.decide(iam.currentStudentId(req), resource.consent(), resource.version()));
    }

    @PostMapping("/events") Map<String, Object> events(HttpServletRequest req, @Valid @RequestBody AnalyticsEventsResource resource) {
        var student = iam.currentStudentId(req);
        limits.require(student, Category.ANALYTICS);
        var accepted = analytics.ingest(student, req.getHeader("X-UPCX-Client"), req.getHeader("X-UPCX-App-Version"), resource.toEvents());
        return Map.of("accepted", accepted);
    }

    private static Map<String, Object> body(AnalyticsService.State state) {
        var version = state.version() == null ? AnalyticsService.CONSENT_VERSION : state.version();
        return Map.of("consent", state.consent(), "version", version, "current_version", AnalyticsService.CONSENT_VERSION,
            "experiments", state.experiments());
    }
}
