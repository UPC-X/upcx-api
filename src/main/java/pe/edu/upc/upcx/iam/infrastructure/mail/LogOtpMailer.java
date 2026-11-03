package pe.edu.upc.upcx.iam.infrastructure.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Staging writes its mail to the log, so testing never spends the production quota nor reaches a real mailbox. */
@Component
@Lazy(false)
@ConditionalOnProperty(name = "upcx.mail-provider", havingValue = "log")
class LogOtpMailer implements OtpMailer {
    private static final Logger log = LoggerFactory.getLogger(LogOtpMailer.class);

    LogOtpMailer(@Value("${upcx.web-origin}") String webOrigin) {
        // A code in the log opens the account it belongs to, so only staging may start this way.
        if (!webOrigin.contains("staging")) throw new IllegalStateException("The log mailer only runs on staging, not on " + webOrigin);
    }

    @Override
    public void deliver(String key, String recipient, String subject, String text) {
        log.info("Correo de staging, no enviado. Para {} | {} | {}", recipient, subject, text.replace('\n', ' '));
    }
}
