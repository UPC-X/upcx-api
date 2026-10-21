package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ResetResource(@NotNull UUID challengeId, @NotBlank @Pattern(regexp="[0-9]{6}") String code, @NotBlank @Size(max=72) String password) {}
