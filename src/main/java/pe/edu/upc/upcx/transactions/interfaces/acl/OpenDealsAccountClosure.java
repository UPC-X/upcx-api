package pe.edu.upc.upcx.transactions.interfaces.acl;

import java.util.UUID;
import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.iam.application.internal.outboundservices.AccountClosure;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.DealRepository;

/** Someone is counting on an open deal, so it has to close first. Closed deals stay as the other person's record. */
@Component
public class OpenDealsAccountClosure implements AccountClosure {
    private final DealRepository deals;

    public OpenDealsAccountClosure(DealRepository deals) { this.deals = deals; }

    @Override public void requireClosable(UUID student) {
        if (deals.countOpenFor(student) > 0) throw DomainException.conflict("account.open_deals");
    }
}
