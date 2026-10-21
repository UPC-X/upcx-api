package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Stars for the other participant of a completed deal, an optional comment, and the deal they rate. */
public record ReviewResource(@Min(1) @Max(5) int rating, @Size(max=1000) String comment, UUID dealId) {}
