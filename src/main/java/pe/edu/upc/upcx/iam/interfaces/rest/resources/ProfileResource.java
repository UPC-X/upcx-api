package pe.edu.upc.upcx.iam.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import pe.edu.upc.upcx.iam.domain.model.commands.UpdateProfileCommand;

public record ProfileResource(@NotBlank @Size(max=80) String name, @Size(max=30) String campus, @Size(max=80) String career,
    @Size(max=20) String cycle, @NotBlank @Pattern(regexp="es|en") String language,
    @Pattern(regexp="|[0-9+ ]{6,20}") String paymentPhone) {
    public UpdateProfileCommand toCommand() { return new UpdateProfileCommand(name, campus, career, cycle, language, paymentPhone); }
}
