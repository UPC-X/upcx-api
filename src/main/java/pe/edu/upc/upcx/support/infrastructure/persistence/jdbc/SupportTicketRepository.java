package pe.edu.upc.upcx.support.infrastructure.persistence.jdbc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.support.domain.model.aggregates.SupportTicket;
import pe.edu.upc.upcx.support.domain.model.aggregates.GuestSupportTicket;

@Repository
public class SupportTicketRepository {
    private final JdbcClient db;
    public record TicketPage(List<Map<String,Object>> items, long total) {}

    public SupportTicketRepository(JdbcClient db) { this.db = db; }

    public Map<String,Object> insert(SupportTicket ticket) {
        return db.sql("INSERT INTO support_tickets(id,student_id,subject,body) VALUES (?,?,?,?) RETURNING id,subject,body,status,created_at")
            .params(ticket.id(), ticket.studentId(), ticket.subject(), ticket.body()).query().singleRow();
    }

    public Map<String,Object> insertGuest(GuestSupportTicket ticket) {
        return db.sql("INSERT INTO support_tickets(id,contact_email,subject,body) VALUES (?,?,?,?) RETURNING id,status")
            .params(ticket.id(), ticket.email(), ticket.subject(), ticket.body()).query().singleRow();
    }

    public TicketPage own(UUID student, Pagination page) {
        var total = db.sql("SELECT count(*) FROM support_tickets WHERE student_id=?").param(student).query(Long.class).single();
        var items = db.sql("SELECT id,subject,body,status,created_at FROM support_tickets WHERE student_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?")
            .params(student, page.limit(), page.offset()).query().listOfRows();
        return new TicketPage(items, total);
    }
}
