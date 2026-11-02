package pe.edu.upc.upcx.iam.application.internal.outboundservices;

import java.util.UUID;

/** What the other contexts do when a student closes their account, without IAM depending on them. */
public interface AccountClosure {
    /** Refuses with a domain error while this context still needs the account. */
    default void requireClosable(UUID student) {}

    /** Removes, inside the closing transaction, what this context keeps only for the student's own use. */
    default void close(UUID student) {}
}
