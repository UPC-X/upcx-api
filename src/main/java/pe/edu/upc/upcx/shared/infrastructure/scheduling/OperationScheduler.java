package pe.edu.upc.upcx.shared.infrastructure.scheduling;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs every context's housekeeping at start-up and every six hours. Render Free sleeps, so the start-up run catches
 * up on what was missed. A failing task is logged and never stops the other tasks or the start-up.
 */
@Component
public class OperationScheduler {
    private static final Logger log = LoggerFactory.getLogger(OperationScheduler.class);
    private final List<MaintenanceTask> tasks;

    public OperationScheduler(List<MaintenanceTask> tasks) { this.tasks = List.copyOf(tasks); }

    @Scheduled(cron = "0 15 */6 * * *")
    @EventListener(ApplicationReadyEvent.class)
    public void catchUp() {
        for (var task : tasks) {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.error("Maintenance task {} failed; it runs again on the next schedule", task.getClass().getSimpleName(), e);
            }
        }
    }
}
