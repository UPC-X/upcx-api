package pe.edu.upc.upcx.communication.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record MessageResource(@NotBlank @Size(max=2000) String content, UUID clientId) {}
