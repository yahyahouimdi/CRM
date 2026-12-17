package tn.enit.crm.sales.service;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.crm.sales.domain.Lead;
import tn.enit.crm.sales.domain.LeadStatus;
import tn.enit.crm.sales.dto.SalesDtos.ConvertLeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.LeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.LeadResponse;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityRequest;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityResponse;
import tn.enit.crm.sales.events.EventPublisher;
import tn.enit.crm.sales.repository.LeadRepository;
import tn.enit.crm.sales.web.NotFoundException;

/** Gestion des leads : création (publie {@code crm.sales.lead-created}), conversion, disqualification. */
@Service
public class LeadService {

    public static final String TOPIC_LEAD_CREATED = "crm.sales.lead-created";

    private final LeadRepository leads;
    private final OpportunityService opportunities;
    private final EventPublisher events;

    public LeadService(LeadRepository leads, OpportunityService opportunities, EventPublisher events) {
        this.leads = leads;
        this.opportunities = opportunities;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<LeadResponse> list(LeadStatus status) {
        List<Lead> result = status == null ? leads.findAllByOrderByCreatedAtDesc()
                : leads.findByStatusOrderByCreatedAtDesc(status);
        return result.stream().map(LeadResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public LeadResponse get(Long id) {
        return LeadResponse.from(find(id));
    }

    @Transactional
    public LeadResponse create(LeadRequest r, Long currentUserId) {
        Long owner = r.ownerId() != null ? r.ownerId() : currentUserId;
        if (owner == null) {
            throw new IllegalArgumentException("Le commercial responsable (ownerId) est obligatoire");
        }
        Lead lead = leads.save(new Lead(r.title().trim(), r.companyName(), r.contactName(), r.email(), r.phone(),
                r.source(), owner));
        events.publish(TOPIC_LEAD_CREATED, "lead/" + lead.getId(),
                new LeadCreated(lead.getId(), owner, lead.getSource().name(), Instant.now()));
        return LeadResponse.from(lead);
    }

    /** Conversion : crée une opportunité (étape NEW) liée au lead et à un client existant. */
    @Transactional
    public OpportunityResponse convert(Long id, ConvertLeadRequest r) {
        Lead lead = find(id);
        lead.convert();
        String title = r.title() != null && !r.title().isBlank() ? r.title() : lead.getTitle();
        return opportunities.create(new OpportunityRequest(title, r.customerId(), r.amount(), null,
                r.expectedCloseDate(), lead.getOwnerId()), lead.getOwnerId(), lead.getId());
    }

    @Transactional
    public LeadResponse disqualify(Long id) {
        Lead lead = find(id);
        lead.disqualify();
        return LeadResponse.from(lead);
    }

    private Lead find(Long id) {
        return leads.findById(id).orElseThrow(() -> new NotFoundException("Lead " + id + " introuvable"));
    }

    public record LeadCreated(Long leadId, Long ownerId, String source, Instant occurredAt) { }
}
