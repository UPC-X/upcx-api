package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.Size;
import java.util.UUID;

/** The deal being cancelled and, optionally, why. */
public record DealCancellationResource(UUID dealId, @Size(max=300) String reason) {
    public static final DealCancellationResource NONE = new DealCancellationResource(null, null);
}
