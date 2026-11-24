package pe.edu.upc.upcx.analytics.domain.model.valueobjects;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * The only events a client may send and the only properties each may carry (TS07, report section 8.2.8). Anything
 * else is refused, so text, identifiers of people, contact data or images can never reach the provider.
 */
public final class EventCatalog {
    private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_.]{0,47}");
    private static final Set<String> EXPERIMENTS = Set.of(Experiments.CONTACT);
    private static final Map<String, Set<String>> CLIENT_EVENTS = Map.of(
        "experiment_exposed", Set.of("experiment", "variant"),
        "search_completed", Set.of("filters", "results", "has_query"),
        "listing_detail_viewed", Set.of("visit"),
        "listing_detail_ended", Set.of("visit", "outcome", "active_seconds"),
        "listing_saved", Set.of("visit"),
        "task_technical_failure", Set.of("task", "error_code"));
    private static final Set<String> OUTCOMES = Set.of("contact", "favorite", "none", "incomplete");

    private EventCatalog() {}

    public static boolean isClientEvent(String name) { return CLIENT_EVENTS.containsKey(name); }

    /** Refuses an unknown event, an unknown property or a value outside its kind. */
    public static void requireValid(String name, Map<String, Object> properties) {
        var allowed = CLIENT_EVENTS.get(name);
        if (allowed == null) throw DomainException.invalid("analytics.event_unknown");
        for (var entry : properties.entrySet()) {
            if (!allowed.contains(entry.getKey())) throw DomainException.invalid("analytics.property_not_allowed");
            if (!validValue(entry.getKey(), entry.getValue())) throw DomainException.invalid("analytics.property_invalid");
        }
        if (name.equals("experiment_exposed") && !EXPERIMENTS.contains(String.valueOf(properties.get("experiment"))))
            throw DomainException.invalid("analytics.property_invalid");
    }

    private static boolean validValue(String key, Object value) {
        return switch (key) {
            case "filters", "results", "active_seconds" -> value instanceof Integer n && n >= 0 && n <= 100_000;
            case "has_query" -> value instanceof Boolean;
            case "variant" -> "A".equals(value) || "B".equals(value);
            case "outcome" -> OUTCOMES.contains(value);
            case "visit" -> value instanceof String s && s.matches("[0-9a-f-]{36}");
            default -> value instanceof String s && CODE.matcher(s).matches();
        };
    }
}
