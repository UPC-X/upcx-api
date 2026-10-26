package pe.edu.upc.upcx.support.application.internal;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.support.domain.model.aggregates.SupportTicket;
import pe.edu.upc.upcx.support.domain.model.aggregates.GuestSupportTicket;
import pe.edu.upc.upcx.support.infrastructure.persistence.jdbc.SupportTicketRepository;
import pe.edu.upc.upcx.support.infrastructure.persistence.jdbc.SupportTicketRepository.TicketPage;

@Service
public class SupportTicketService {
    private final SupportTicketRepository tickets;
    public SupportTicketService(SupportTicketRepository tickets) { this.tickets = tickets; }

    @Transactional
    public Map<String,Object> create(UUID student, String subject, String body) {
        return tickets.insert(SupportTicket.create(student, subject, body));
    }

    @Transactional
    public Map<String,Object> createGuest(String email, String subject, String body) {
        return tickets.insertGuest(GuestSupportTicket.create(email, subject, body));
    }

    public TicketPage own(UUID student, Pagination page) { return tickets.own(student, page); }
}
