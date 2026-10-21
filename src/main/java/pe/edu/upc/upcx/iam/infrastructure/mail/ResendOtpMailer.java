package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "upcx.mail-provider", havingValue = "resend")
class ResendOtpMailer implements OtpMailer {
    private final RestClient client;
    private final URI endpoint;
    private final String apiKey;
    private final String from;

    @Autowired
    ResendOtpMailer(@Value("${upcx.resend-api-key:}") String apiKey,
                   @Value("${upcx.mail-from}") String from,
                   @Value("${upcx.resend-url:https://api.resend.com/emails}") String endpoint) {
        this(client(), apiKey, from, endpoint);
    }

    ResendOtpMailer(RestClient client, String apiKey, String from, String endpoint) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Configura RESEND_API_KEY para el proveedor Resend.");
        }
        if (from == null || from.isBlank()) {
            throw new IllegalArgumentException("Configura MAIL_FROM para el proveedor Resend.");
        }
        this.endpoint = URI.create(endpoint);
        var host = this.endpoint.getHost();
        var localTest = "http".equals(this.endpoint.getScheme())
            && List.of("localhost", "127.0.0.1", "[::1]").contains(host == null ? "" : host);
        if (host == null || this.endpoint.getUserInfo() != null
            || !("https".equals(this.endpoint.getScheme()) || localTest)) {
            throw new IllegalArgumentException("RESEND_URL debe usar HTTPS; HTTP se permite solo en loopback para pruebas.");
        }
        this.client = client;
        this.apiKey = apiKey;
        this.from = from;
    }

    private static RestClient client() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public void send(UUID challengeId, String recipient, String purpose, String code) {
        try {
            client.post().uri(endpoint)
                .header("Authorization", "Bearer " + apiKey)
                .header("Idempotency-Key", "upcx-otp/" + challengeId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("from", from, "to", List.of(recipient),
                    "subject", OtpMailer.subject(purpose, OtpMailer.locale()),
                    "text", OtpMailer.text(code, OtpMailer.locale())))
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) throw OtpMailer.unavailable();
                    return null;
                });
        } catch (RestClientException e) {
            throw OtpMailer.unavailable();
        }
    }
}
