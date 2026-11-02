package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.iam.infrastructure.mail.HttpMailApi.Refusal;

/** Tries each configured provider in order, so one exhausted free quota does not stop anyone from getting a code. */
final class FailoverOtpMailer implements OtpMailer {
    private static final Logger log = LoggerFactory.getLogger(FailoverOtpMailer.class);
    private final List<HttpMailApi> providers;

    FailoverOtpMailer(List<HttpMailApi> providers) {
        this.providers = List.copyOf(providers);
        // The only way to confirm from the logs that a newly configured fallback was picked up.
        log.info("Proveedores de correo, en orden: {}", providers());
    }

    List<String> providers() { return providers.stream().map(HttpMailApi::name).toList(); }

    @Override
    public void deliver(String key, String recipient, String subject, String text) {
        var mail = new HttpMailApi.Mail(key, recipient, subject, text);
        var refusals = EnumSet.noneOf(Refusal.class);
        for (var provider : providers) {
            var refusal = provider.deliver(mail);
            if (refusal.isEmpty()) return;
            log.warn("{} no aceptó un correo: {}", provider.name(), refusal.get());
            refusals.add(refusal.get());
        }
        throw failure(refusals);
    }

    // "In a few minutes" is honest only while a provider may simply be down; a spent quota comes back when it resets.
    private static ResponseStatusException failure(Set<Refusal> refusals) {
        if (refusals.contains(Refusal.UNAVAILABLE)) return OtpMailer.unavailable();
        if (refusals.contains(Refusal.DAILY_QUOTA)) return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "mail.daily_quota");
        if (refusals.contains(Refusal.MONTHLY_QUOTA)) return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "mail.monthly_quota");
        return OtpMailer.unavailable();
    }
}
