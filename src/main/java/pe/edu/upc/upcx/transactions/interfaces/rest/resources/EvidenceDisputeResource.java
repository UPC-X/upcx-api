package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.Size;

/** What the receiver does not recognise about the payment, optionally. */
public record EvidenceDisputeResource(@Size(max=300) String note) {}
