package pe.edu.upc.upcx.transactions.infrastructure.scheduling;

import org.springframework.stereotype.Component;
import pe.edu.upc.upcx.shared.infrastructure.scheduling.MaintenanceTask;
import pe.edu.upc.upcx.transactions.application.internal.DealExpiryService;

@Component
public class DealExpiryTask implements MaintenanceTask {
    private final DealExpiryService expiry;

    public DealExpiryTask(DealExpiryService expiry) { this.expiry = expiry; }

    @Override
    public void run() { expiry.expireOverdue(); }
}
