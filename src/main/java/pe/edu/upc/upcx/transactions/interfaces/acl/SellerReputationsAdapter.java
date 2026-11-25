package pe.edu.upc.upcx.transactions.interfaces.acl;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pe.edu.upc.upcx.marketplace.application.internal.outboundservices.SellerReputations;
import pe.edu.upc.upcx.transactions.infrastructure.persistence.jdbc.ReputationQueryRepository;

@Service
public class SellerReputationsAdapter implements SellerReputations {
    private final ReputationQueryRepository reputations;

    public SellerReputationsAdapter(ReputationQueryRepository reputations) { this.reputations = reputations; }

    @Override public Map<UUID, Map<String,Object>> of(Collection<UUID> sellers) { return reputations.ofSellers(sellers); }
}
