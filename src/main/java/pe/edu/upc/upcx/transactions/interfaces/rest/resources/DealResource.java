package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

public record DealResource(@NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
    @NotBlank String campus, @NotBlank @Size(max=200) String meetingPoint, @NotNull OffsetDateTime meetingAt) {
    public DealTerms toTerms() { return new DealTerms(price, campus, meetingPoint, meetingAt); }
}
