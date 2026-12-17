package tn.enit.crm.sales.service;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tn.enit.crm.sales.events.IdempotencyGuard;

/** Traitement idempotent des événements reçus du domaine client. */
@Service
public class CustomerEventsHandler {

    private static final Logger LOG = LoggerFactory.getLogger(CustomerEventsHandler.class);

    private final OpportunityService opportunities;
    private final IdempotencyGuard idempotency;

    public CustomerEventsHandler(OpportunityService opportunities, IdempotencyGuard idempotency) {
        this.opportunities = opportunities;
        this.idempotency = idempotency;
    }

    /** @return true si l'événement a été traité, false s'il l'avait déjà été (doublon ignoré). */
    public boolean onCustomerDeleted(String eventId, Map<String, Object> data) {
        if (idempotency.alreadyProcessed(eventId)) {
            LOG.info("Événement déjà traité, ignoré id={}", eventId);
            return false;
        }
        Object raw = data == null ? null : data.get("customerId");
        if (!(raw instanceof Number customerId)) {
            throw new IllegalArgumentException("customerId manquant dans crm.customer.deleted");
        }
        int count = opportunities.anonymizeCustomer(customerId.longValue());
        idempotency.markProcessed(eventId);
        LOG.info("Client {} supprimé (motif {}) : {} opportunité(s) anonymisée(s)", customerId, data.get("reason"), count);
        return true;
    }
}
