package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CredentialsResource(@NotBlank @Size(max=254) String email, @NotBlank @Size(max=72) String password) {}
