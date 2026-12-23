package tn.enit.crm.customer.audit;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditRepository extends JpaRepository<AuditEntry, Long> {

    List<AuditEntry> findByResourceTypeAndResourceIdOrderByOccurredAtDescIdDesc(String resourceType, Long resourceId,
                                                                          Pageable page);

    List<AuditEntry> findByActorIdOrderByOccurredAtDescIdDesc(Long actorId, Pageable page);

    List<AuditEntry> findAllByOrderByOccurredAtDescIdDesc(Pageable page);
}
