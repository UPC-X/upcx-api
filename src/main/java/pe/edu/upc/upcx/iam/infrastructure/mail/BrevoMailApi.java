package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Brevo answers 402 without credits and 429 over its limits, with no promise of when it takes mail again. */
final class BrevoMailApi implements HttpMailApi {
    private final RestClient client;
    private final URI endpoint;
    private final String apiKey;
    private final HttpMailSupport.Sender sender;

    BrevoMailApi(RestClient client, String apiKey, String from, String endpoint) {
        this.apiKey = HttpMailSupport.required(apiKey, "BREVO_API_KEY", name());
        this.sender = HttpMailSupport.Sender.of(HttpMailSupport.required(from, "MAIL_FROM", name()));
        this.endpoint = HttpMailSupport.endpoint(endpoint, "BREVO_URL");
        this.client = client;
    }

    @Override public String name() { return "Brevo"; }

    @Override
    public Optional<Refusal> deliver(Mail mail) {
        try {
            return client.post().uri(endpoint)
                .header("api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("sender", sender.as("name", "email"), "to", List.of(Map.of("email", mail.recipient())),
                    "subject", mail.subject(), "textContent", mail.text()))
                .exchange((request, response) -> outcome(response));
        } catch (RestClientException e) {
            return Optional.of(Refusal.UNAVAILABLE);
        }
    }

    private static Optional<Refusal> outcome(ClientHttpResponse response) throws java.io.IOException {
        var status = response.getStatusCode();
        if (status.is2xxSuccessful()) return Optional.empty();
        return Optional.of(status.value() == 402 || status.value() == 429 ? Refusal.EXHAUSTED : Refusal.UNAVAILABLE);
    }
}
