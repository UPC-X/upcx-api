package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.Min;
import java.util.UUID;

/** The deal being accepted and the revision of its terms the participant read. */
public record DealAcceptanceResource(UUID dealId, @Min(1) Integer revision) {
    public static final DealAcceptanceResource NONE = new DealAcceptanceResource(null, null);
}
