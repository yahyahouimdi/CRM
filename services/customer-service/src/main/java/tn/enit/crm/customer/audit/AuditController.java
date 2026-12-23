package tn.enit.crm.customer.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit")
@Tag(name = "Audit")
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Journal d'audit des accès aux données clients (ADMIN) : filtre par client ou par utilisateur")
    public List<Map<String, Object>> search(@RequestParam(required = false) Long customerId,
                                            @RequestParam(required = false) Long actorId,
                                            @RequestParam(defaultValue = "100") int limit) {
        return audit.search(customerId, actorId, limit);
    }
}
