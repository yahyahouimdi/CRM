package tn.enit.crm.sales.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Opportunité : affaire en cours avec un client. Le nom du client est une copie locale
 * dénormalisée (obtenue par Dapr service invocation à la création) : sales-service n'accède
 * jamais à la base de customer-service.
 */
@Entity
@Table(name = "opportunities")
public class Opportunity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "customer_name", nullable = false)
    private String customerName;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency = "TND";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Stage stage = Stage.NEW;

    @Column(name = "expected_close_date")
    private LocalDate expectedCloseDate;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "lead_id")
    private Long leadId;

    @Column(name = "lost_reason")
    private String lostReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "closed_at")
    private Instant closedAt;

    protected Opportunity() {
    }

    public Opportunity(String title, Long customerId, String customerName, BigDecimal amount, String currency,
                       LocalDate expectedCloseDate, Long ownerId, Long leadId) {
        this.title = title;
        this.customerId = customerId;
        this.customerName = customerName;
        this.amount = amount;
        this.currency = currency == null ? "TND" : currency;
        this.expectedCloseDate = expectedCloseDate;
        this.ownerId = ownerId;
        this.leadId = leadId;
    }

    /** Change d'étape après validation par {@link StageTransitionPolicy}. */
    public void moveTo(Stage target, String lostReason) {
        String refusal = StageTransitionPolicy.check(stage, target);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        this.stage = target;
        this.updatedAt = Instant.now();
        if (target.isClosed()) {
            this.closedAt = updatedAt;
            this.lostReason = target == Stage.LOST ? lostReason : null;
        }
    }

    public void update(String title, BigDecimal amount, LocalDate expectedCloseDate) {
        if (stage.isClosed()) {
            throw new IllegalStateException("Une opportunité close ne peut plus être modifiée");
        }
        this.title = title;
        this.amount = amount;
        this.expectedCloseDate = expectedCloseDate;
        this.updatedAt = Instant.now();
    }

    /** RGPD : le client a été supprimé, on retire son nom de la copie locale. */
    public void anonymizeCustomer() {
        this.customerName = "Client supprimé";
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public Long getCustomerId() { return customerId; }
    public String getCustomerName() { return customerName; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Stage getStage() { return stage; }
    public LocalDate getExpectedCloseDate() { return expectedCloseDate; }
    public Long getOwnerId() { return ownerId; }
    public Long getLeadId() { return leadId; }
    public String getLostReason() { return lostReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getClosedAt() { return closedAt; }
}
