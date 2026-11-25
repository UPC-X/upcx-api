package pe.edu.upc.upcx.analytics.infrastructure.posthog;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink;

/**
 * Sends events to PostHog's batch endpoint on one background thread. The queue is bounded: when PostHog is slow or
 * down, events are dropped and counted in the log instead of holding memory or threads of the API.
 */
public class PostHogSink implements AnalyticsSink {
    private static final Logger log = LoggerFactory.getLogger(PostHogSink.class);
    private final RestClient http;
    private final String apiKey;
    private final String url;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(200),
        runnable -> { var t = new Thread(runnable, "posthog-sink"); t.setDaemon(true); return t; },
        (runnable, pool) -> log.warn("Analítica saturada: se descartó un lote de eventos."));

    public PostHogSink(String apiKey, String host) {
        var client = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(factory).build();
        this.apiKey = apiKey;
        this.url = host.replaceAll("/+$", "") + "/batch/";
    }

    @Override
    public void send(List<Captured> events) {
        if (events.isEmpty()) return;
        var batch = new ArrayList<Map<String, Object>>();
        for (var e : events) {
            var properties = new HashMap<String, Object>(e.properties());
            // The request comes from the API, so its IP would only locate the server: never resolve it.
            properties.put("$geoip_disable", true);
            batch.add(Map.of("event", e.name(), "distinct_id", e.analyticsId().toString(), "uuid", e.id().toString(),
                "timestamp", e.occurredAt().toString(), "properties", properties));
        }
        var body = Map.of("api_key", apiKey, "historical_migration", false, "batch", batch);
        worker.execute(() -> {
            try {
                http.post().uri(url).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();
            } catch (RuntimeException ex) {
                log.warn("PostHog no recibió {} eventos: {}", batch.size(), ex.getClass().getSimpleName());
            }
        });
    }
}
