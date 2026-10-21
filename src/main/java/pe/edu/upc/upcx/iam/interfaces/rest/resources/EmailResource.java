package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailResource(@NotBlank @Size(max=254) String email) {}
