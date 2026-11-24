package pe.edu.upc.upcx.analytics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import pe.edu.upc.upcx.analytics.domain.model.valueobjects.ExperimentAssignment;

class ExperimentAssignmentTest {
    @Test
    void theSameParticipantAlwaysGetsTheSameCondition() {
        var key = UUID.randomUUID();
        var first = ExperimentAssignment.variant("ex02_contacto", key);
        for (int i = 0; i < 20; i++) assertThat(ExperimentAssignment.variant("ex02_contacto", key)).isEqualTo(first);
    }

    @Test
    void conditionsAreBalancedAcrossParticipants() {
        int b = 0, total = 4000;
        for (int i = 0; i < total; i++) if (ExperimentAssignment.variant("ex02_contacto", UUID.randomUUID()).equals("B")) b++;
        assertThat(b).isBetween(total * 45 / 100, total * 55 / 100);
    }
}
