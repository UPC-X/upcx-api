package pe.edu.upc.upcx.analytics.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.analytics.infrastructure.persistence.jdbc.AnalyticsConsentRepository;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;

/** A closed account stops being measured, and its pseudonymous key is forgotten. */
@Component
public class AnalyticsAccountClosure implements AccountClosure {
    private final AnalyticsConsentRepository consents;

    public AnalyticsAccountClosure(AnalyticsConsentRepository consents) { this.consents = consents; }

    @Override public void close(UUID student) { consents.delete(student); }
}
