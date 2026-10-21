package pe.edu.upc.upcx.shared.infrastructure.scheduling;

/** Housekeeping a bounded context runs on its own data. The scheduler only decides when it runs. */
public interface MaintenanceTask {
    void run();
}
