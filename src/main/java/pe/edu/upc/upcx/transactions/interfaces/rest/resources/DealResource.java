package pe.edu.upc.upcx.transactions.interfaces.rest.resources;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;

/** The terms of a proposal or a revision: where and when are optional. Only a revision names the deal it changes. */
public record DealResource(@NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") @Digits(integer=8,fraction=2) BigDecimal price,
    @NotBlank String campus, @Size(max=200) String meetingPoint, OffsetDateTime meetingAt, UUID dealId) {
    public DealTerms toTerms() { return new DealTerms(price, campus, meetingPoint, meetingAt); }
}
