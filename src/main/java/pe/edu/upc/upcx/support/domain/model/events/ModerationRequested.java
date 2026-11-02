package pe.edu.upc.upcx.support.domain.model.events;

import java.util.UUID;

/** A report was stored and someone on the team has to look at it. It names the report, never who is involved. */
public record ModerationRequested(UUID reportId, String subject, String reason) {}
