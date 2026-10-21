package pe.edu.upc.upcx.support.domain.model.aggregates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

class SupportRequestsTest {
    @Test
    void reportRequiresAKnownReasonAndKeepsAnOptionalTrimmedExplanation() {
        var reporter = UUID.randomUUID();
        var listing = UUID.randomUUID();
        assertThat(Report.create(reporter, listing, "other", "  Explicación sintética  ").detail()).isEqualTo("Explicación sintética");
        assertThat(Report.create(reporter, listing, "misleading", "  ").detail()).isNull();
        assertThat(Report.create(reporter, listing, "offensive", null).detail()).isNull();
        assertThatThrownBy(() -> Report.create(reporter, listing, null, null)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Report.create(reporter, listing, "unknown", null)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Report.create(reporter, listing, "other", "x".repeat(1001))).isInstanceOf(DomainException.class);
    }

    @Test
    void ticketRequiresTextWithinTheSubjectAndBodyBounds() {
        var student = UUID.randomUUID();
        var ticket = SupportTicket.create(student, " Asunto sintético ", " Detalle sintético ");
        assertThat(ticket.subject()).isEqualTo("Asunto sintético");
        assertThat(ticket.body()).isEqualTo("Detalle sintético");
        assertThat(SupportTicket.create(student, "x".repeat(100), "x".repeat(2000)).id()).isNotNull();
        for (var subject : new String[]{null, " ", "x".repeat(101)})
            assertThatThrownBy(() -> SupportTicket.create(student, subject, "Detalle")).isInstanceOf(DomainException.class);
        for (var body : new String[]{null, " ", "x".repeat(2001)})
            assertThatThrownBy(() -> SupportTicket.create(student, "Asunto", body)).isInstanceOf(DomainException.class);
    }
}
