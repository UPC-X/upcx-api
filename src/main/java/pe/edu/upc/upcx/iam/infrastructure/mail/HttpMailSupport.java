package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** What the mail providers share: the bounded HTTP client and how the configured values are read. */
final class HttpMailSupport {
    private static final Pattern NAMED_ADDRESS = Pattern.compile("^\\s*(.*?)\\s*<([^<>\\s]+@[^<>\\s]+)>\\s*$");

    private HttpMailSupport() {}

    /** Short limits, so a provider that hangs leaves time for the next one before the client gives up. */
    static RestClient client() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    static String required(String value, String variable, String provider) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Configura " + variable + " para el proveedor " + provider + ".");
        return value;
    }

    static URI endpoint(String url, String variable) {
        var endpoint = URI.create(url);
        var host = endpoint.getHost();
        var localTest = "http".equals(endpoint.getScheme())
            && List.of("localhost", "127.0.0.1", "[::1]").contains(host == null ? "" : host);
        if (host == null || endpoint.getUserInfo() != null || !("https".equals(endpoint.getScheme()) || localTest)) {
            throw new IllegalArgumentException(variable + " debe usar HTTPS; HTTP se permite solo en loopback para pruebas.");
        }
        return endpoint;
    }

    /** MAIL_FROM as the providers that separate the display name from the address need it. */
    record Sender(String name, String email) {
        static Sender of(String from) {
            var named = NAMED_ADDRESS.matcher(from);
            return named.matches() ? new Sender(named.group(1), named.group(2)) : new Sender("", from.strip());
        }

        Map<String,String> as(String nameField, String emailField) {
            var sender = new LinkedHashMap<String,String>();
            if (!name.isEmpty()) sender.put(nameField, name);
            sender.put(emailField, email);
            return sender;
        }
    }
}
