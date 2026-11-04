package pe.edu.upc.upcx.iam.infrastructure.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "upcx.mail-provider", havingValue = "smtp", matchIfMissing = true)
class SmtpOtpMailer implements OtpMailer {
    private final JavaMailSender sender;
    private final String from;

    SmtpOtpMailer(JavaMailSender sender, @Value("${upcx.mail-from}") String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void deliver(String key, String recipient, String subject, String text) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(text);
        try {
            sender.send(message);
        } catch (MailException e) {
            throw OtpMailer.unavailable();
        }
    }
}
