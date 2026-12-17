package tn.enit.crm.sales.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.crm.sales.domain.Opportunity;
import tn.enit.crm.sales.domain.Stage;
import tn.enit.crm.sales.dto.SalesDtos.CustomerSummary;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityRequest;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityResponse;
import tn.enit.crm.sales.dto.SalesDtos.StageChangeRequest;
import tn.enit.crm.sales.dto.SalesDtos.UpdateOpportunityRequest;
import tn.enit.crm.sales.events.EventPublisher;
import tn.enit.crm.sales.repository.OpportunityRepository;
import tn.enit.crm.sales.web.NotFoundException;

/**
 * Pipeline commercial. Tout changement d'étape publie {@code crm.sales.opportunity-stage-changed},
 * plus {@code opportunity-won} ou {@code opportunity-lost} à la clôture (via l'outbox).
 */
@Service
public class OpportunityService {

    public static final String TOPIC_STAGE_CHANGED = "crm.sales.opportunity-stage-changed";
    public static final String TOPIC_WON = "crm.sales.opportunity-won";
    public static final String TOPIC_LOST = "crm.sales.opportunity-lost";

    private final OpportunityRepository opportunities;
    private final CustomerDirectory customers;
    private final EventPublisher events;
    private final Counter wonCounter;
    private final DistributionSummary wonAmount;

    public OpportunityService(OpportunityRepository opportunities, CustomerDirectory customers,
                              EventPublisher events, MeterRegistry metrics) {
        this.opportunities = opportunities;
        this.customers = customers;
        this.events = events;
        // Métriques métier : crm_opportunities_won_total et crm_opportunity_amount_sum/_count
        this.wonCounter = Counter.builder("crm_opportunities_won")
                .description("Opportunités gagnées").register(metrics);
        this.wonAmount = DistributionSummary.builder("crm_opportunity_amount")
                .description("Montant des opportunités gagnées").tag("outcome", "won").register(metrics);
    }

    @Transactional(readOnly = true)
    public List<OpportunityResponse> search(Stage stage, Long ownerId, Long customerId) {
        return opportunities.search(stage, ownerId, customerId).stream().map(OpportunityResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public OpportunityResponse get(Long id) {
        return OpportunityResponse.from(find(id));
    }

    @Transactional
    public OpportunityResponse create(OpportunityRequest r, Long currentUserId, Long leadId) {
        Long owner = r.ownerId() != null ? r.ownerId() : currentUserId;
        if (owner == null) {
            throw new IllegalArgumentException("Le commercial responsable (ownerId) est obligatoire");
        }
        // Vérification de l'existence du client + copie locale de son nom (Dapr service invocation)
        CustomerSummary customer = customers.get(r.customerId());
        Opportunity o = opportunities.save(new Opportunity(r.title().trim(), customer.id(), customer.name(),
                r.amount(), r.currency(), r.expectedCloseDate(), owner, leadId));
        publishStageChanged(o, null);
        return OpportunityResponse.from(o);
    }

    @Transactional
    public OpportunityResponse update(Long id, UpdateOpportunityRequest r) {
        Opportunity o = find(id);
        o.update(r.title().trim(), r.amount(), r.expectedCloseDate());
        return OpportunityResponse.from(o);
    }

    @Transactional
    public OpportunityResponse changeStage(Long id, StageChangeRequest r) {
        Opportunity o = find(id);
        Stage from = o.getStage();
        o.moveTo(r.stage(), r.lostReason());
        publishStageChanged(o, from);
        if (o.getStage() == Stage.WON) {
            events.publish(TOPIC_WON, subject(o), OpportunityClosed.of(o));
            wonCounter.increment();
            wonAmount.record(o.getAmount().doubleValue());
        } else if (o.getStage() == Stage.LOST) {
            events.publish(TOPIC_LOST, subject(o), OpportunityClosed.of(o));
        }
        return OpportunityResponse.from(o);
    }

    /** Réaction à {@code crm.customer.deleted} : anonymisation de la copie locale du client. */
    @Transactional
    public int anonymizeCustomer(Long customerId) {
        List<Opportunity> list = opportunities.findByCustomerId(customerId);
        list.forEach(Opportunity::anonymizeCustomer);
        return list.size();
    }

    private void publishStageChanged(Opportunity o, Stage from) {
        events.publish(TOPIC_STAGE_CHANGED, subject(o), new StageChanged(o.getId(), o.getCustomerId(),
                o.getOwnerId(), from == null ? null : from.name(), o.getStage().name(), o.getAmount(),
                o.getCurrency(), Instant.now()));
    }

    private Opportunity find(Long id) {
        return opportunities.findById(id).orElseThrow(() -> new NotFoundException("Opportunité " + id + " introuvable"));
    }

    private static String subject(Opportunity o) {
        return "opportunity/" + o.getId();
    }

    public record StageChanged(Long opportunityId, Long customerId, Long ownerId, String fromStage, String toStage,
                               BigDecimal amount, String currency, Instant occurredAt) { }

    public record OpportunityClosed(Long opportunityId, String title, Long customerId, String customerName,
                                    Long ownerId, BigDecimal amount, String currency, String lostReason,
                                    Instant occurredAt) {
        static OpportunityClosed of(Opportunity o) {
            return new OpportunityClosed(o.getId(), o.getTitle(), o.getCustomerId(), o.getCustomerName(),
                    o.getOwnerId(), o.getAmount(), o.getCurrency(), o.getLostReason(), Instant.now());
        }
    }
}
