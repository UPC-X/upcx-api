package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Resend names its quota errors, and documents that the daily one resets at midnight UTC. */
final class ResendMailApi implements HttpMailApi {
    private final RestClient client;
    private final URI endpoint;
    private final String apiKey;
    private final String from;

    ResendMailApi(RestClient client, String apiKey, String from, String endpoint) {
        this.apiKey = HttpMailSupport.required(apiKey, "RESEND_API_KEY", name());
        this.from = HttpMailSupport.required(from, "MAIL_FROM", name());
        this.endpoint = HttpMailSupport.endpoint(endpoint, "RESEND_URL");
        this.client = client;
    }

    @Override public String name() { return "Resend"; }

    @Override
    public Optional<Refusal> deliver(Mail mail) {
        try {
            return client.post().uri(endpoint)
                .header("Authorization", "Bearer " + apiKey)
                .header("Idempotency-Key", mail.key())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("from", from, "to", List.of(mail.recipient()), "subject", mail.subject(), "text", mail.text()))
                .exchange((request, response) -> outcome(response));
        } catch (RestClientException e) {
            return Optional.of(Refusal.UNAVAILABLE);
        }
    }

    private static Optional<Refusal> outcome(ClientHttpResponse response) throws IOException {
        if (response.getStatusCode().is2xxSuccessful()) return Optional.empty();
        if (response.getStatusCode().value() != 429) return Optional.of(Refusal.UNAVAILABLE);
        // Only the error's name is looked for; the rest of the body is dropped unread.
        var body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        if (body.contains("daily_quota_exceeded")) return Optional.of(Refusal.DAILY_QUOTA);
        if (body.contains("monthly_quota_exceeded")) return Optional.of(Refusal.MONTHLY_QUOTA);
        return Optional.of(Refusal.UNAVAILABLE);
    }
}
