package pe.edu.upc.upcx.iam.domain.model.aggregates;

import java.util.UUID;

/** A UPC account. It becomes verified the first time its owner proves access to the mailbox. */
public record Student(UUID id, String email, String name, String passwordHash, boolean verified,
    String campus, String career, String cycle, String language, String paymentPhone) {
    public boolean hasPassword() { return passwordHash != null; }
}
