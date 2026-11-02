package pe.edu.upc.upcx.support.application.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.support.domain.model.events.ModerationRequested;

/** Tells the team a report arrived. It is already stored by then, so a notice that fails never fails the report. */
@Component
public class ModerationNotifier {
    private static final Logger log = LoggerFactory.getLogger(ModerationNotifier.class);
    private final IamContextFacade iam;
    private final String recipient;

    public ModerationNotifier(IamContextFacade iam, @Value("${upcx.moderation-email:}") String recipient) {
        this.iam = iam; this.recipient = recipient;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void notifyTeam(ModerationRequested request) {
        if (recipient.isBlank()) {
            log.warn("Reporte {} sin aviso: falta MODERATION_EMAIL.", request.reportId());
            return;
        }
        try {
            iam.sendMail("upcx-moderation/" + request.reportId(), recipient, "UPC-X · Nuevo reporte", text(request));
        } catch (RuntimeException e) {
            log.warn("No se pudo avisar del reporte {}.", request.reportId());
        }
    }

    // Identifiers only: the detail stays in the database, away from any mailbox.
    private static String text(ModerationRequested request) {
        return "Hay un reporte nuevo por revisar.\nSobre: " + request.subject() + "\nMotivo: " + request.reason()
            + "\nIdentificador: " + request.reportId();
    }
}
