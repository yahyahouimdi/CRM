package tn.enit.crm.sales.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tn.enit.crm.sales.domain.Lead;
import tn.enit.crm.sales.domain.LeadSource;
import tn.enit.crm.sales.domain.LeadStatus;
import tn.enit.crm.sales.domain.Opportunity;
import tn.enit.crm.sales.domain.Stage;
import tn.enit.crm.sales.dto.SalesDtos.ConvertLeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.CustomerSummary;
import tn.enit.crm.sales.dto.SalesDtos.LeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityRequest;
import tn.enit.crm.sales.dto.SalesDtos.StageChangeRequest;
import tn.enit.crm.sales.dto.SalesDtos.UpdateOpportunityRequest;
import tn.enit.crm.sales.events.EventPublisher;
import tn.enit.crm.sales.events.IdempotencyGuard;
import tn.enit.crm.sales.repository.LeadRepository;
import tn.enit.crm.sales.repository.OpportunityRepository;
import tn.enit.crm.sales.web.NotFoundException;

class OpportunityServiceTest {

    OpportunityRepository repo = mock(OpportunityRepository.class);
    LeadRepository leadRepo = mock(LeadRepository.class);
    CustomerDirectory customers = mock(CustomerDirectory.class);
    EventPublisher events = mock(EventPublisher.class);
    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    OpportunityService service = new OpportunityService(repo, customers, events, metrics);
    LeadService leads = new LeadService(leadRepo, service, events);

    static Opportunity opportunity(long id, Stage stage) {
        Opportunity o = new Opportunity("Affaire", 1L, "Carthage Digital", new BigDecimal("1000.00"), null, null, 3L, null);
        ReflectionTestUtils.setField(o, "id", id);
        ReflectionTestUtils.setField(o, "stage", stage);
        return o;
    }

    void saveAssignsId(long id) {
        when(repo.save(any(Opportunity.class))).thenAnswer(inv -> {
            Opportunity o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", id);
            return o;
        });
    }

    @Test
    void createChecksCustomerCopiesNameAndPublishesInitialStage() {
        when(customers.get(1L)).thenReturn(new CustomerSummary(1L, "Carthage Digital"));
        saveAssignsId(42);

        var created = service.create(new OpportunityRequest("Nouvelle affaire", 1L, new BigDecimal("5000"), null, null, null), 3L, null);

        assertThat(created.customerName()).isEqualTo("Carthage Digital");
        assertThat(created.stage()).isEqualTo(Stage.NEW);
        assertThat(created.currency()).isEqualTo("TND");
        verify(events).publish(eq(OpportunityService.TOPIC_STAGE_CHANGED), eq("opportunity/42"), any());
    }

    @Test
    void createFailsWhenCustomerDoesNotExist() {
        when(customers.get(9L)).thenThrow(new IllegalArgumentException("Le client 9 n'existe pas"));
        assertThatThrownBy(() -> service.create(new OpportunityRequest("X", 9L, BigDecimal.ONE, null, null, null), 3L, null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void winningPublishesWonEventAndRecordsBusinessMetrics() {
        Opportunity o = opportunity(1, Stage.NEGOTIATION);
        when(repo.findById(1L)).thenReturn(Optional.of(o));

        var result = service.changeStage(1L, new StageChangeRequest(Stage.WON, null));

        assertThat(result.stage()).isEqualTo(Stage.WON);
        assertThat(result.closedAt()).isNotNull();
        verify(events).publish(eq(OpportunityService.TOPIC_STAGE_CHANGED), eq("opportunity/1"), any());
        verify(events).publish(eq(OpportunityService.TOPIC_WON), eq("opportunity/1"), any());
        assertThat(metrics.counter("crm_opportunities_won").count()).isEqualTo(1);
        assertThat(metrics.summary("crm_opportunity_amount", "outcome", "won").totalAmount()).isEqualTo(1000.0);
    }

    @Test
    void losingKeepsReasonAndPublishesLostEvent() {
        Opportunity o = opportunity(2, Stage.QUALIFIED);
        when(repo.findById(2L)).thenReturn(Optional.of(o));

        var result = service.changeStage(2L, new StageChangeRequest(Stage.LOST, "Budget gelé"));

        assertThat(result.lostReason()).isEqualTo("Budget gelé");
        verify(events).publish(eq(OpportunityService.TOPIC_LOST), eq("opportunity/2"), any());
    }

    @Test
    void forbiddenTransitionIsRejectedWithoutEvent() {
        Opportunity o = opportunity(3, Stage.NEW);
        when(repo.findById(3L)).thenReturn(Optional.of(o));

        assertThatThrownBy(() -> service.changeStage(3L, new StageChangeRequest(Stage.WON, null)))
                .isInstanceOf(IllegalStateException.class);
        verify(events, never()).publish(any(), any(), any());
    }

    @Test
    void closedOpportunityCannotBeEdited() {
        when(repo.findById(4L)).thenReturn(Optional.of(opportunity(4, Stage.WON)));
        assertThatThrownBy(() -> service.update(4L, new UpdateOpportunityRequest("T", BigDecimal.TEN, null)))
                .isInstanceOf(IllegalStateException.class);
        when(repo.findById(5L)).thenReturn(Optional.of(opportunity(5, Stage.NEW)));
        assertThat(service.update(5L, new UpdateOpportunityRequest("Nouveau titre", BigDecimal.TEN, null)).title())
                .isEqualTo("Nouveau titre");
        when(repo.findById(6L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(6L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void customerDeletionAnonymizesAndIsIdempotent() {
        Opportunity o = opportunity(7, Stage.NEW);
        when(repo.findByCustomerId(1L)).thenReturn(List.of(o));
        IdempotencyGuard guard = mock(IdempotencyGuard.class);
        CustomerEventsHandler handler = new CustomerEventsHandler(service, guard);

        when(guard.alreadyProcessed("evt-1")).thenReturn(false);
        assertThat(handler.onCustomerDeleted("evt-1", Map.of("customerId", 1, "reason", "GDPR_ERASURE"))).isTrue();
        assertThat(o.getCustomerName()).isEqualTo("Client supprimé");
        verify(guard).markProcessed("evt-1");

        when(guard.alreadyProcessed("evt-1")).thenReturn(true);
        assertThat(handler.onCustomerDeleted("evt-1", Map.of("customerId", 1))).isFalse();
        verify(repo, times(1)).findByCustomerId(1L);

        when(guard.alreadyProcessed("evt-2")).thenReturn(false);
        assertThatThrownBy(() -> handler.onCustomerDeleted("evt-2", Map.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leadLifecycleCreateConvertDisqualify() {
        when(leadRepo.save(any(Lead.class))).thenAnswer(inv -> {
            Lead l = inv.getArgument(0);
            ReflectionTestUtils.setField(l, "id", 11L);
            return l;
        });
        var created = leads.create(new LeadRequest("Site web", "Acme", "Ali", null, null, LeadSource.WEBSITE, null), 3L);
        assertThat(created.ownerId()).isEqualTo(3L);
        verify(events).publish(eq(LeadService.TOPIC_LEAD_CREATED), eq("lead/11"), any());

        Lead lead = new Lead("Site web", "Acme", "Ali", null, null, LeadSource.WEBSITE, 3L);
        ReflectionTestUtils.setField(lead, "id", 11L);
        when(leadRepo.findById(11L)).thenReturn(Optional.of(lead));
        when(customers.get(1L)).thenReturn(new CustomerSummary(1L, "Acme"));
        saveAssignsId(50);

        var opp = leads.convert(11L, new ConvertLeadRequest(1L, null, new BigDecimal("3000"), null));
        assertThat(opp.leadId()).isEqualTo(11L);
        assertThat(opp.title()).isEqualTo("Site web");
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.CONVERTED);
        assertThatThrownBy(() -> leads.disqualify(11L)).isInstanceOf(IllegalStateException.class);

        when(leadRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(lead));
        assertThat(leads.list(null)).hasSize(1);
        assertThat(leads.get(11L).status()).isEqualTo(LeadStatus.CONVERTED);
    }
}
