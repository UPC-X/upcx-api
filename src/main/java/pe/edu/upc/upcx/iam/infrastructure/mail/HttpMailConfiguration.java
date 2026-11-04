package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.util.ArrayList;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

/** Resend is required; Brevo and Mailjet join as fallbacks once their keys are configured, in that order. */
@Configuration
@ConditionalOnProperty(name = "upcx.mail-provider", havingValue = "resend")
class HttpMailConfiguration {
    // Eager even under lazy startup, so a missing key fails the deploy instead of the first student's code.
    @Bean
    @Lazy(false)
    OtpMailer httpOtpMailer(@Value("${upcx.mail-from}") String from,
                            @Value("${upcx.resend-api-key:}") String resendKey,
                            @Value("${upcx.resend-url:https://api.resend.com/emails}") String resendUrl,
                            @Value("${upcx.brevo-api-key:}") String brevoKey,
                            @Value("${upcx.brevo-url:https://api.brevo.com/v3/smtp/email}") String brevoUrl,
                            @Value("${upcx.mailjet-api-key:}") String mailjetKey,
                            @Value("${upcx.mailjet-secret-key:}") String mailjetSecret,
                            @Value("${upcx.mailjet-url:https://api.mailjet.com/v3.1/send}") String mailjetUrl) {
        var client = HttpMailSupport.client();
        var providers = new ArrayList<HttpMailApi>();
        providers.add(new ResendMailApi(client, resendKey, from, resendUrl));
        if (!brevoKey.isBlank()) providers.add(new BrevoMailApi(client, brevoKey, from, brevoUrl));
        if (!mailjetKey.isBlank() || !mailjetSecret.isBlank()) providers.add(new MailjetMailApi(client, mailjetKey, mailjetSecret, from, mailjetUrl));
        return new FailoverOtpMailer(providers);
    }
}
