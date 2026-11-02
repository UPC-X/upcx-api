package pe.edu.upc.upcx.support.infrastructure.persistence.jdbc;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.support.domain.model.aggregates.StudentReport;

@Repository
public class StudentReportRepository {
    private final JdbcClient db;
    public StudentReportRepository(JdbcClient db) { this.db = db; }

    /** Empty when the reporter already has an open report about this student; the index settles concurrent ones. */
    public Optional<Map<String,Object>> insert(StudentReport report) {
        return db.sql("INSERT INTO student_reports(id,reporter_id,reported_id,conversation_id,message_id,reason,detail) VALUES (?,?,?,?,?,?,?)"
            + " ON CONFLICT (reporter_id,reported_id) WHERE status IN ('open','reviewing') DO NOTHING"
            + " RETURNING id,reported_id,conversation_id,message_id,reason,detail,status,created_at")
            .params(report.id(), report.reporterId(), report.reportedId(), report.conversationId(), report.messageId(), report.reason(), report.detail())
            .query().listOfRows().stream().findFirst();
    }
}
