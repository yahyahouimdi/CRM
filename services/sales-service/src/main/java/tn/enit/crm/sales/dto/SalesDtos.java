package tn.enit.crm.sales.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import tn.enit.crm.sales.domain.Lead;
import tn.enit.crm.sales.domain.LeadSource;
import tn.enit.crm.sales.domain.LeadStatus;
import tn.enit.crm.sales.domain.Opportunity;
import tn.enit.crm.sales.domain.Stage;

/** DTO de l'API sales-service. */
public final class SalesDtos {

    private SalesDtos() {
    }

    public record LeadRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 200) String companyName,
            @Size(max = 200) String contactName,
            @Email String email,
            @Pattern(regexp = "^[+0-9 .()-]{6,20}$", message = "numéro de téléphone invalide") String phone,
            @NotNull LeadSource source,
            Long ownerId) { }

    public record LeadResponse(Long id, String title, String companyName, String contactName, String email,
                               String phone, LeadSource source, LeadStatus status, Long ownerId, Instant createdAt) {
        public static LeadResponse from(Lead l) {
            return new LeadResponse(l.getId(), l.getTitle(), l.getCompanyName(), l.getContactName(), l.getEmail(),
                    l.getPhone(), l.getSource(), l.getStatus(), l.getOwnerId(), l.getCreatedAt());
        }
    }

    /** Conversion d'un lead : le client doit déjà exister dans customer-service. */
    public record ConvertLeadRequest(
            @NotNull Long customerId,
            @Size(max = 200) String title,
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            LocalDate expectedCloseDate) { }

    public record OpportunityRequest(
            @NotBlank @Size(max = 200) String title,
            @NotNull Long customerId,
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            @Pattern(regexp = "^[A-Z]{3}$", message = "code devise ISO 4217 attendu") String currency,
            LocalDate expectedCloseDate,
            Long ownerId) { }

    public record UpdateOpportunityRequest(
            @NotBlank @Size(max = 200) String title,
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            LocalDate expectedCloseDate) { }

    public record StageChangeRequest(@NotNull Stage stage, @Size(max = 500) String lostReason) { }

    public record OpportunityResponse(Long id, String title, Long customerId, String customerName, BigDecimal amount,
                                      String currency, Stage stage, LocalDate expectedCloseDate, Long ownerId,
                                      Long leadId, String lostReason, Instant createdAt, Instant updatedAt,
                                      Instant closedAt) {
        public static OpportunityResponse from(Opportunity o) {
            return new OpportunityResponse(o.getId(), o.getTitle(), o.getCustomerId(), o.getCustomerName(),
                    o.getAmount(), o.getCurrency(), o.getStage(), o.getExpectedCloseDate(), o.getOwnerId(),
                    o.getLeadId(), o.getLostReason(), o.getCreatedAt(), o.getUpdatedAt(), o.getClosedAt());
        }
    }

    /** Vue minimale d'un client renvoyée par customer-service (Dapr service invocation). */
    public record CustomerSummary(Long id, String name) { }
}
