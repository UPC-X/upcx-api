package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.util.Optional;

/** One HTTPS mail provider. Render Free blocks the outbound SMTP ports, so hosted environments send only this way. */
interface HttpMailApi {
    /**
     * Why a provider did not take a message. Its response is never kept: it can contain credentials or personal data.
     * Only the daily and monthly quotas say when sending can resume; exhausted means the provider gave no such promise.
     */
    enum Refusal { DAILY_QUOTA, MONTHLY_QUOTA, EXHAUSTED, UNAVAILABLE }

    record Mail(String key, String recipient, String subject, String text) {
        // The text holds the access code.
        @Override public String toString() { return "Mail[" + key + "]"; }
    }

    String name();

    /** Empty when the provider accepted the message. */
    Optional<Refusal> deliver(Mail mail);
}
