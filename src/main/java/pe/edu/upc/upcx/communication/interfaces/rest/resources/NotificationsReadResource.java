package pe.edu.upc.upcx.communication.interfaces.rest.resources;

import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record NotificationsReadResource(@Size(max=100) List<@NotNull UUID> ids) {}
