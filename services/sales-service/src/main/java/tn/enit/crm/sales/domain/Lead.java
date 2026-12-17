package tn.enit.crm.sales.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Lead : piste commerciale non encore qualifiée, convertible en opportunité. */
@Entity
@Table(name = "leads")
public class Lead {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(name = "company_name")
    private String companyName;

    @Column(name = "contact_name")
    private String contactName;

    private String email;
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LeadSource source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LeadStatus status = LeadStatus.NEW;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Lead() {
    }

    public Lead(String title, String companyName, String contactName, String email, String phone,
                LeadSource source, Long ownerId) {
        this.title = title;
        this.companyName = companyName;
        this.contactName = contactName;
        this.email = email;
        this.phone = phone;
        this.source = source;
        this.ownerId = ownerId;
    }

    public void convert() {
        requireNew();
        this.status = LeadStatus.CONVERTED;
    }

    public void disqualify() {
        requireNew();
        this.status = LeadStatus.DISQUALIFIED;
    }

    private void requireNew() {
        if (status != LeadStatus.NEW) {
            throw new IllegalStateException("Le lead est déjà " + status);
        }
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getCompanyName() { return companyName; }
    public String getContactName() { return contactName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public LeadSource getSource() { return source; }
    public LeadStatus getStatus() { return status; }
    public Long getOwnerId() { return ownerId; }
    public Instant getCreatedAt() { return createdAt; }
}
