package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TermsResource(@NotBlank @Size(max=20) String version) {}
