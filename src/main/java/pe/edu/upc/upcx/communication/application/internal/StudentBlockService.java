package pe.edu.upc.upcx.communication.application.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.StudentBlockRepository;
import pe.edu.upc.upcx.communication.infrastructure.persistence.jdbc.StudentBlockRepository.BlockPage;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;

/** A block closes new contact in both directions, and the refusal does not say who blocked whom. */
@Service
public class StudentBlockService {
    private final StudentBlockRepository blocks;
    private final IamContextFacade iam;

    public StudentBlockService(StudentBlockRepository blocks, IamContextFacade iam) { this.blocks = blocks; this.iam = iam; }

    @Transactional
    public void block(UUID blocker, UUID blocked) {
        if (blocker.equals(blocked)) throw DomainException.invalid("block.self");
        iam.requireVerifiedStudent(blocked);
        blocks.add(blocker, blocked);
    }

    @Transactional
    public void unblock(UUID blocker, UUID blocked) { blocks.remove(blocker, blocked); }

    public BlockPage blockedBy(UUID blocker, Pagination page) { return blocks.page(blocker, page); }

    public void requireContactOpen(UUID one, UUID other) {
        if (blocks.contactClosedBetween(one, other)) throw DomainException.forbidden("contact.closed");
    }

    public boolean hasBlocked(UUID blocker, UUID blocked) { return blocks.has(blocker, blocked); }
}
