package pe.edu.upc.upcx.support.interfaces.rest.resources;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record StudentReportResource(@NotBlank @Pattern(regexp="harassment|threats|fraud|spam|inappropriate|other") String reason,
                                    @Size(max=1000) String detail, UUID conversationId, UUID messageId) {}
