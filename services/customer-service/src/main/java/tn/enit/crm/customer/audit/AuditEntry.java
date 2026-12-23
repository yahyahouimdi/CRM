package tn.enit.crm.customer.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Une ligne du journal d'audit : qui a fait quoi, sur quelle donnée client, quand, avec quel résultat. */
@Entity
@Table(name = "audit_log")
public class AuditEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "actor_name")
    private String actorName;

    @Column(name = "actor_roles")
    private String actorRoles;

    @Column(nullable = false)
    private String action;

    @Column(name = "resource_type", nullable = false)
    private String resourceType;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "http_method", nullable = false)
    private String httpMethod;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "trace_id")
    private String traceId;

    protected AuditEntry() {
    }

    public AuditEntry(Long actorId, String actorName, String actorRoles, String action, String resourceType,
                      Long resourceId, String httpMethod, int httpStatus, String traceId) {
        this.occurredAt = Instant.now();
        this.actorId = actorId;
        this.actorName = actorName;
        this.actorRoles = actorRoles;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.httpMethod = httpMethod;
        this.httpStatus = httpStatus;
        this.traceId = traceId;
    }

    public Long getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Long getActorId() {
        return actorId;
    }

    public String getActorName() {
        return actorName;
    }

    public String getActorRoles() {
        return actorRoles;
    }

    public String getAction() {
        return action;
    }

    public String getResourceType() {
        return resourceType;
    }

    public Long getResourceId() {
        return resourceId;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getTraceId() {
        return traceId;
    }
}
