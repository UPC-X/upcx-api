package pe.edu.upc.upcx.support.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ReportResource(@NotBlank @Pattern(regexp="prohibited_item|misleading|suspected_fraud|offensive|other") String reason,
                             @Size(max=1000) String detail) {}
