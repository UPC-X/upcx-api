package pe.edu.upc.upcx.support.application.internal;

import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.interfaces.acl.CommunicationContextFacade;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.support.domain.model.aggregates.StudentReport;
import pe.edu.upc.upcx.support.domain.model.events.ModerationRequested;
import pe.edu.upc.upcx.support.infrastructure.persistence.jdbc.StudentReportRepository;

@Service
public class StudentReportCommandService {
    private final IamContextFacade iam;
    private final CommunicationContextFacade communication;
    private final StudentReportRepository reports;
    private final ApplicationEventPublisher events;

    public StudentReportCommandService(IamContextFacade iam, CommunicationContextFacade communication, StudentReportRepository reports, ApplicationEventPublisher events) {
        this.iam = iam; this.communication = communication; this.reports = reports; this.events = events;
    }

    /** Someone who already closed their account can still be reported for a conversation that took place. */
    @Transactional
    public Map<String,Object> create(UUID reporter, UUID reported, String reason, String detail, UUID conversationId, UUID messageId) {
        var report = StudentReport.create(reporter, reported, conversationId, messageId, reason, detail);
        if (conversationId != null) communication.requireReportContext(reporter, reported, conversationId, messageId);
        else iam.requireVerifiedStudent(reported);
        var receipt = reports.insert(report).orElseThrow(() -> DomainException.conflict("student_report.already_open"));
        events.publishEvent(new ModerationRequested(report.id(), "persona", report.reason()));
        return receipt;
    }
}
