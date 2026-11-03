package pe.edu.upc.upcx.media.infrastructure.storage;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Eager even under lazy startup, so a wrong configuration fails the deploy instead of the first upload. */
@Component
@Lazy(false)
@ConditionalOnProperty(name="upcx.media-storage", havingValue="r2")
public class R2MediaStorage implements MediaStorage {
    private volatile S3Client client;
    private final String bucket;
    private final String publicBucket;
    private final String mediaBase;
    private final String zoneId;
    private final String purgeToken;
    private final URI endpoint;
    private final String accessKey;
    private final String secretKey;

    @Autowired
    public R2MediaStorage(@Value("${upcx.r2.endpoint:}") String endpoint,
                   @Value("${upcx.r2.bucket:}") String bucket,
                   @Value("${upcx.r2.access-key-id:}") String accessKey,
                   @Value("${upcx.r2.secret-access-key:}") String secretKey,
                   @Value("${upcx.r2.public-bucket:}") String publicBucket,
                   @Value("${upcx.media-base:}") String mediaBase,
                   @Value("${upcx.cloudflare.zone-id:}") String zoneId,
                   @Value("${upcx.cloudflare.purge-token:}") String purgeToken) {
        if (endpoint.isBlank() || bucket.isBlank() || accessKey.isBlank() || secretKey.isBlank())
            throw new IllegalStateException("Configura el endpoint, bucket y credenciales de R2.");
        var uri = URI.create(endpoint);
        boolean local = "http".equals(uri.getScheme()) && java.util.List.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !local) throw new IllegalStateException("R2 requiere un endpoint HTTPS.");
        this.bucket = bucket; this.publicBucket = publicBucket; this.endpoint = uri;
        this.mediaBase = mediaBase.replaceAll("/+$", ""); this.zoneId = zoneId; this.purgeToken = purgeToken;
        this.accessKey = accessKey; this.secretKey = secretKey;
        if (!this.mediaBase.isBlank()) {
            var base = URI.create(this.mediaBase);
            if (!"https".equals(base.getScheme()) || base.getHost() == null || base.getRawQuery() != null
                || base.getRawFragment() != null || base.getUserInfo() != null || publicBucket.isBlank())
                throw new IllegalStateException("MEDIA_URL requiere HTTPS y R2_PUBLIC_BUCKET separado del privado.");
            // A removed photo stays in the public cache unless it can be purged.
            if (zoneId.isBlank() || purgeToken.isBlank())
                throw new IllegalStateException("MEDIA_URL requiere CLOUDFLARE_ZONE_ID y CLOUDFLARE_PURGE_TOKEN.");
        }
        if (!publicBucket.isBlank() && publicBucket.equals(bucket)) throw new IllegalStateException("El bucket de fotos públicas debe ser distinto del privado.");
        if (!zoneId.isBlank() && !zoneId.matches("[a-fA-F0-9]{32}")) throw new IllegalStateException("CLOUDFLARE_ZONE_ID inválido.");
    }

    public R2MediaStorage(String endpoint, String bucket, String accessKey, String secretKey) {
        this(endpoint, bucket, accessKey, secretKey, "", "", "", "");
    }

    private S3Client client() {
        var existing = client;
        if (existing != null) return existing;
        synchronized (this) {
            if (client == null) client = S3Client.builder()
            .endpointOverride(endpoint)
            .region(Region.of("auto"))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
            .overrideConfiguration(ClientOverrideConfiguration.builder()
                .apiCallTimeout(Duration.ofSeconds(20)).apiCallAttemptTimeout(Duration.ofSeconds(10)).build())
            .build();
            return client;
        }
    }

    private boolean isPublicKey(String key) { return key.matches("listing/[0-9a-f-]{36}/(full|thumb)"); }
    private String bucket(String key) { return !publicBucket.isBlank() && isPublicKey(key) ? publicBucket : bucket; }

    @Override public void put(String key, Path source) throws IOException {
        put(key, source, "image/png");
    }

    @Override public void put(String key, Path source, String contentType) throws IOException {
        try {
            client().putObject(PutObjectRequest.builder().bucket(bucket(key)).key(key).contentType(contentType)
                .cacheControl(isPublicKey(key) ? "public, max-age=31536000, immutable" : "no-store").build(), RequestBody.fromFile(source));
        } catch (SdkException e) { throw new IOException("No se pudo guardar el archivo en R2.", e); }
    }

    @Override public StoredObject get(String key) throws IOException {
        try {
            var response = client().getObject(GetObjectRequest.builder().bucket(bucket(key)).key(key).build());
            return new StoredObject(response, response.response().contentLength(), response.response().contentType());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) throw new NoSuchFileException(key);
            throw new IOException("No se pudo leer el archivo de R2.", e);
        } catch (SdkException e) { throw new IOException("No se pudo leer el archivo de R2.", e); }
    }

    @Override public void delete(String key) throws IOException {
        try {
            client().deleteObject(DeleteObjectRequest.builder().bucket(bucket(key)).key(key).build());
        } catch (SdkException e) { throw new IOException("No se pudo eliminar el archivo de R2.", e); }
    }

    @Override public Optional<URI> publicUrl(String key) {
        return !mediaBase.isBlank() && isPublicKey(key) ? Optional.of(URI.create(mediaBase + "/" + key)) : Optional.empty();
    }

    @Override public void purge(String key) throws IOException {
        var url = publicUrl(key);
        if (url.isEmpty()) return;
        var payload = "{\"files\":[\"" + url.get().toASCIIString() + "\"]}";
        var request = HttpRequest.newBuilder(URI.create("https://api.cloudflare.com/client/v4/zones/" + zoneId + "/purge_cache"))
            .header("Authorization", "Bearer " + purgeToken).header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.ofString(payload)).build();
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2 || !response.body().matches("(?s).*\\\"success\\\"\\s*:\\s*true.*"))
                throw new IOException("El CDN no aceptó la purga de una foto eliminada.");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Purga interrumpida.", e); }
    }

    @PreDestroy public void close() { var current = client; if (current != null) current.close(); }
}
