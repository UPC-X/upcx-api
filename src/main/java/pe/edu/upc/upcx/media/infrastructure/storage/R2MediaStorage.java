package pe.edu.upc.upcx.media.infrastructure.storage;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

@Component
@ConditionalOnProperty(name="upcx.media-storage", havingValue="r2")
public class R2MediaStorage implements MediaStorage {
    private final S3Client client;
    private final String bucket;

    public R2MediaStorage(@Value("${upcx.r2.endpoint:}") String endpoint,
                   @Value("${upcx.r2.bucket:}") String bucket,
                   @Value("${upcx.r2.access-key-id:}") String accessKey,
                   @Value("${upcx.r2.secret-access-key:}") String secretKey) {
        if (endpoint.isBlank() || bucket.isBlank() || accessKey.isBlank() || secretKey.isBlank())
            throw new IllegalStateException("Configura el endpoint, bucket y credenciales de R2.");
        var uri = URI.create(endpoint);
        boolean local = "http".equals(uri.getScheme()) && java.util.List.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !local) throw new IllegalStateException("R2 requiere un endpoint HTTPS.");
        this.bucket = bucket;
        client = S3Client.builder()
            .endpointOverride(uri)
            .region(Region.of("auto"))
            .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
            .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
            .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
            .overrideConfiguration(ClientOverrideConfiguration.builder()
                .apiCallTimeout(Duration.ofSeconds(20)).apiCallAttemptTimeout(Duration.ofSeconds(10)).build())
            .build();
    }

    @Override public void put(String key, Path source) throws IOException {
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType("image/png").build(), RequestBody.fromFile(source));
        } catch (SdkException e) { throw new IOException("No se pudo guardar el archivo en R2.", e); }
    }

    @Override public StoredObject get(String key) throws IOException {
        try {
            var response = client.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
            return new StoredObject(response, response.response().contentLength());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) throw new NoSuchFileException(key);
            throw new IOException("No se pudo leer el archivo de R2.", e);
        } catch (SdkException e) { throw new IOException("No se pudo leer el archivo de R2.", e); }
    }

    @Override public void delete(String key) throws IOException {
        try {
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (SdkException e) { throw new IOException("No se pudo eliminar el archivo de R2.", e); }
    }

    @PreDestroy public void close() { client.close(); }
}
