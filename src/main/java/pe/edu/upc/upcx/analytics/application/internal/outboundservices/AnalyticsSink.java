package pe.edu.upc.upcx.analytics.application.internal.outboundservices;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Where accepted events go. Sending never blocks or fails the request that produced them. */
public interface AnalyticsSink {
    record Captured(UUID id, String name, UUID analyticsId, Instant occurredAt, Map<String, Object> properties) {}

    void send(List<Captured> events);
}
