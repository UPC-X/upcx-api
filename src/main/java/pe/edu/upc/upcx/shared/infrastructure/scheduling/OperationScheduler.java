package pe.edu.upc.upcx.shared.infrastructure.scheduling;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Render Free sleeps, so missed runs are caught up the next time the process starts. */
@Component
public class OperationScheduler {
    private final OperationMaintenance maintenance;

    public OperationScheduler(OperationMaintenance maintenance) { this.maintenance = maintenance; }

    @Scheduled(cron = "0 15 */6 * * *")
    @EventListener(ApplicationReadyEvent.class)
    public void catchUp() { maintenance.catchUp(); }
}
