package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Mailjet reports each message's own status in the body, so only that status proves the message was taken. */
final class MailjetMailApi implements HttpMailApi {
    private static final Pattern ACCEPTED = Pattern.compile("\"Status\"\\s*:\\s*\"success\"");
    private final RestClient client;
    private final URI endpoint;
    private final String credentials;
    private final HttpMailSupport.Sender sender;

    MailjetMailApi(RestClient client, String apiKey, String secretKey, String from, String endpoint) {
        var pair = HttpMailSupport.required(apiKey, "MAILJET_API_KEY", name()) + ":" + HttpMailSupport.required(secretKey, "MAILJET_SECRET_KEY", name());
        this.credentials = Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8));
        this.sender = HttpMailSupport.Sender.of(HttpMailSupport.required(from, "MAIL_FROM", name()));
        this.endpoint = HttpMailSupport.endpoint(endpoint, "MAILJET_URL");
        this.client = client;
    }

    @Override public String name() { return "Mailjet"; }

    @Override
    public Optional<Refusal> deliver(Mail mail) {
        try {
            return client.post().uri(endpoint)
                .header("Authorization", "Basic " + credentials)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("Messages", List.of(Map.of("From", sender.as("Name", "Email"), "To", List.of(Map.of("Email", mail.recipient())),
                    "Subject", mail.subject(), "TextPart", mail.text()))))
                .exchange((request, response) -> outcome(response));
        } catch (RestClientException e) {
            return Optional.of(Refusal.UNAVAILABLE);
        }
    }

    private static Optional<Refusal> outcome(ClientHttpResponse response) throws IOException {
        var status = response.getStatusCode();
        if (status.value() == 429) return Optional.of(Refusal.EXHAUSTED);
        if (!status.is2xxSuccessful()) return Optional.of(Refusal.UNAVAILABLE);
        var body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        return ACCEPTED.matcher(body).find() ? Optional.empty() : Optional.of(Refusal.UNAVAILABLE);
    }
}
