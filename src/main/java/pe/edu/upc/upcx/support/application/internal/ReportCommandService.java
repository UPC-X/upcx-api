package pe.edu.upc.upcx.support.application.internal;

import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.marketplace.interfaces.acl.MarketplaceContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.support.domain.model.aggregates.Report;
import pe.edu.upc.upcx.support.domain.model.events.ModerationRequested;
import pe.edu.upc.upcx.support.infrastructure.persistence.jdbc.ReportRepository;

@Service
public class ReportCommandService {
    private final MarketplaceContextFacade marketplace;
    private final ReportRepository reports;
    private final ApplicationEventPublisher events;

    public ReportCommandService(MarketplaceContextFacade marketplace, ReportRepository reports, ApplicationEventPublisher events) {
        this.marketplace = marketplace;
        this.reports = reports;
        this.events = events;
    }

    /** Listing lock, duplicate check, receipt and review marker all belong to the same transaction. */
    @Transactional
    public Map<String,Object> create(UUID reporter, UUID listing, String reason, String detail) {
        var report = Report.create(reporter, listing, reason, detail);
        marketplace.requireReportable(listing, reporter);
        if (reports.hasOpen(reporter, listing)) throw DomainException.conflict("report.already_open");
        var receipt = reports.insert(report);
        marketplace.markUnderReview(listing);
        events.publishEvent(new ModerationRequested(report.id(), "aviso", report.reason()));
        return receipt;
    }
}
