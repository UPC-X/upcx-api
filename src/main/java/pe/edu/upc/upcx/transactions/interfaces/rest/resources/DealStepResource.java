package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import java.util.UUID;

/** The deal a confirmation or a no-show report acts on. */
public record DealStepResource(UUID dealId) {
    public static final DealStepResource NONE = new DealStepResource(null);
}
