package pe.edu.upc.upcx.marketplace.interfaces.rest.resources;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import pe.edu.upc.upcx.marketplace.domain.model.commands.SaveListingCommand;

public record SaveListingResource(@NotBlank @Size(max=100) String title, @NotBlank @Size(max=2000) String description,
    @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
    @NotBlank String campus, @NotBlank String category, @Size(max=20) String condition, UUID imageId,
    @Size(max=5) List<@NotNull UUID> imageIds, @Pattern(regexp="product|service|tutoring") String type, Boolean continuous) {
    public SaveListingCommand toCommand() {
        return new SaveListingCommand(title, description, price, campus, category, condition, imageId, imageIds, type, continuous);
    }
}
