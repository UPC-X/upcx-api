package pe.edu.upc.upcx.marketplace.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ListingStatusResource(@NotBlank @Pattern(regexp="available|paused|sold") String status) {}
