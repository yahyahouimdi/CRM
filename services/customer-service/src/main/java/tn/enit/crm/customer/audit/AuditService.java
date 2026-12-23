package tn.enit.crm.customer.audit;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Écrit le journal d'audit (table audit_log + ligne de log JSON « AUDIT » envoyée à Loki).
 * Transaction séparée et erreurs absorbées : un incident d'audit ne bloque jamais la requête.
 */
@Service
public class AuditService {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final Logger LOG = LoggerFactory.getLogger(AuditService.class);

    private final AuditRepository repository;

    public AuditService(AuditRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(AuditEntry entry) {
        try {
            repository.save(entry);
            AUDIT.info("audit action={} resource={}/{} actor={} roles={} status={}", entry.getAction(),
                    entry.getResourceType(), entry.getResourceId(), entry.getActorId(), entry.getActorRoles(),
                    entry.getHttpStatus());
        } catch (RuntimeException e) {
            LOG.error("Écriture du journal d'audit impossible : {}", e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> search(Long customerId, Long actorId, int limit) {
        PageRequest page = PageRequest.of(0, Math.min(Math.max(limit, 1), 500));
        List<AuditEntry> entries;
        if (customerId != null) {
            entries = repository.findByResourceTypeAndResourceIdOrderByOccurredAtDescIdDesc("CUSTOMER", customerId, page);
        } else if (actorId != null) {
            entries = repository.findByActorIdOrderByOccurredAtDescIdDesc(actorId, page);
        } else {
            entries = repository.findAllByOrderByOccurredAtDescIdDesc(page);
        }
        return entries.stream().map(AuditService::toView).toList();
    }

    static Map<String, Object> toView(AuditEntry e) {
        var view = new java.util.LinkedHashMap<String, Object>();
        view.put("occurredAt", e.getOccurredAt());
        view.put("actorId", e.getActorId());
        view.put("actorName", e.getActorName());
        view.put("actorRoles", e.getActorRoles());
        view.put("action", e.getAction());
        view.put("resourceType", e.getResourceType());
        view.put("resourceId", e.getResourceId());
        view.put("httpMethod", e.getHttpMethod());
        view.put("httpStatus", e.getHttpStatus());
        view.put("traceId", e.getTraceId());
        return view;
    }
}
