package pe.edu.upc.upcx.shared.infrastructure.scheduling;

import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Catches up five minutes after startup, then every six hours on the scheduling thread.
 * Providers keep housekeeping dependencies out of a lazy application's startup path.
 */
@Component
@Lazy(false)
public class OperationScheduler {
    private static final Logger log = LoggerFactory.getLogger(OperationScheduler.class);
    private final Supplier<List<MaintenanceTask>> tasks;

    @Autowired
    public OperationScheduler(ObjectProvider<MaintenanceTask> tasks) { this.tasks = () -> tasks.orderedStream().toList(); }
    public OperationScheduler(List<MaintenanceTask> tasks) { var copy = List.copyOf(tasks); this.tasks = () -> copy; }

    @Scheduled(initialDelayString = "${upcx.maintenance.initial-delay:5m}", fixedDelayString = "${upcx.maintenance.interval:6h}")
    public void catchUp() {
        for (var task : tasks.get()) {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.error("Maintenance task {} failed; it runs again on the next schedule", task.getClass().getSimpleName(), e);
            }
        }
    }
}
