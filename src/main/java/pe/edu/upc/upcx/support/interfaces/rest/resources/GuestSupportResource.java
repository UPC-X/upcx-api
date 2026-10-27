package pe.edu.upc.upcx.support.interfaces.rest.resources;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GuestSupportResource(@NotBlank @Email @Size(max=254) String email,
    @NotBlank @Size(max=100) String subject, @NotBlank @Size(max=2000) String body) {}
