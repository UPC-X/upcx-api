package pe.edu.upc.upcx.analytics.application.internal;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink;
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink.Captured;
import pe.edu.upc.upcx.analytics.domain.model.valueobjects.EventCatalog;
import pe.edu.upc.upcx.analytics.domain.model.valueobjects.ExperimentAssignment;
import pe.edu.upc.upcx.analytics.domain.model.valueobjects.Experiments;
import pe.edu.upc.upcx.analytics.infrastructure.persistence.jdbc.AnalyticsConsentRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Consent, assignment and the events that leave the API (US51, US52, TS07, TS08). Every event goes out under the
 * participant's pseudonymous key, with the experiment conditions, the client, the environment and the app version.
 */
@Service
public class AnalyticsService {
    public static final String CONSENT_VERSION = "2026-11";
    public static final int MAX_BATCH = 20;
    public record State(boolean consent, String version, Map<String, String> experiments) {}
    public record ClientEvent(UUID id, String name, Instant occurredAt, Map<String, Object> properties) {}

    private final AnalyticsConsentRepository consents;
    private final AnalyticsSink sink;
    private final String environment;

    public AnalyticsService(AnalyticsConsentRepository consents, AnalyticsSink sink,
                            @Value("${upcx.analytics.environment:local}") String environment) {
        this.consents = consents; this.sink = sink; this.environment = environment;
    }

    /** Without consent there are no conditions: the product shows its usual screens (control A). */
    public State state(UUID student) {
        var consent = consents.find(student).filter(c -> c.granted());
        return new State(consent.isPresent(), consent.map(c -> c.version()).orElse(null),
            consent.map(c -> assignments(c.analyticsId())).orElse(Map.of()));
    }

    /** Granting requires the version the participant read; withdrawing never does. */
    public State decide(UUID student, boolean granted, String version) {
        if (granted && !CONSENT_VERSION.equals(version)) throw DomainException.conflict("analytics.consent_outdated");
        consents.save(student, granted, CONSENT_VERSION);
        return state(student);
    }

    /** Events of a participant who did not consent are dropped: nothing about them leaves the API. */
    public int ingest(UUID student, String client, String appVersion, List<ClientEvent> events) {
        if (events.size() > MAX_BATCH) throw DomainException.invalid("analytics.too_many_events");
        events.forEach(e -> EventCatalog.requireValid(e.name(), e.properties()));
        var consent = consents.find(student).filter(c -> c.granted());
        if (consent.isEmpty()) return 0;
        var key = consent.get().analyticsId();
        var now = Instant.now();
        var captured = new ArrayList<Captured>();
        for (var e : events) {
            // A clock in the future or more than a day behind is the device's, not the event's.
            var at = e.occurredAt() == null || e.occurredAt().isAfter(now) || e.occurredAt().isBefore(now.minusSeconds(86_400)) ? now : e.occurredAt();
            captured.add(new Captured(scoped(key, e.id().toString()), e.name(), key, at, context(key, client, appVersion, e.properties())));
        }
        sink.send(captured);
        return captured.size();
    }

    /** A business fact the API already stored: a message, a listing, an agreement, a completion or a receipt. */
    public void fact(UUID student, String name, UUID subject, String client) {
        consents.find(student).filter(c -> c.granted()).ifPresent(c -> {
            var key = c.analyticsId();
            sink.send(List.of(new Captured(scoped(key, name + ":" + subject), name, key, Instant.now(), context(key, client, null, Map.of()))));
        });
    }

    private Map<String, Object> context(UUID key, String client, String appVersion, Map<String, Object> properties) {
        var all = new LinkedHashMap<String, Object>(properties);
        all.put("client", client == null ? "api" : client);
        all.put("environment", environment);
        if (appVersion != null && appVersion.matches("[0-9A-Za-z.+()_ -]{1,32}")) all.put("app_version", appVersion);
        var set = new LinkedHashMap<String, Object>();
        assignments(key).forEach((experiment, variant) -> {
            all.put("$feature/" + experiment, variant);
            set.put("experiment_" + experiment, variant);
        });
        all.put("$set", set);
        return all;
    }

    private static Map<String, String> assignments(UUID key) {
        var result = new LinkedHashMap<String, String>();
        for (var experiment : Experiments.ACTIVE) result.put(experiment, ExperimentAssignment.variant(experiment, key));
        return result;
    }

    /** The same event retried keeps its id, so the provider stores it once; another participant's never collides. */
    private static UUID scoped(UUID key, String id) {
        return UUID.nameUUIDFromBytes((key + "/" + id).getBytes(StandardCharsets.UTF_8));
    }
}
