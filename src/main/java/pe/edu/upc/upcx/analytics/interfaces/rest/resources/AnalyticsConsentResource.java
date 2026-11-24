package pe.edu.upc.upcx.analytics.interfaces.rest.resources;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code version} names the explanation the participant read; it is required only to grant. */
public record AnalyticsConsentResource(@NotNull Boolean consent, @Size(max = 16) String version) {}
