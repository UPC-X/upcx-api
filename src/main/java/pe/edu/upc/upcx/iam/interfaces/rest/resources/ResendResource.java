package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** The challenge of the sign-up being resent, so the name and password typed at registration carry over. */
public record ResendResource(@NotBlank @Size(max=254) String email, UUID challengeId) {}
