package pe.edu.upc.upcx.analytics.domain.model.valueobjects;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * Variant of one experiment for one participant (TS08). It depends only on the experiment and the pseudonymous key,
 * never on what the participant did, so web and Android show the same condition and a retry never reassigns it.
 */
public final class ExperimentAssignment {
    private ExperimentAssignment() {}

    public static String variant(String experiment, UUID analyticsId) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest((experiment + ":" + analyticsId).getBytes(StandardCharsets.UTF_8));
            return (digest[0] & 1) == 0 ? "A" : "B";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
