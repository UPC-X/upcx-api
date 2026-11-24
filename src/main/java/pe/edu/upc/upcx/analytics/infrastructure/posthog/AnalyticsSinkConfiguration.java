package pe.edu.upc.upcx.analytics.infrastructure.posthog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pe.edu.upc.upcx.analytics.application.internal.outboundservices.AnalyticsSink;

/** Without a PostHog key, events are accepted and discarded: local runs and CI never reach the provider. */
@Configuration
class AnalyticsSinkConfiguration {
    @Bean
    AnalyticsSink analyticsSink(@Value("${upcx.analytics.posthog-key:}") String key,
                                @Value("${upcx.analytics.posthog-host:https://us.i.posthog.com}") String host) {
        if (key.isBlank()) return events -> {};
        return new PostHogSink(key, host);
    }
}
