package tn.enit.crm.sales.web;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.sales.service.CustomerEventsHandler;

/**
 * Point de réception des événements livrés par le sidecar Dapr (abonnement déclaratif
 * {@code dapr/subscriptions/sales-service.yaml}). Le corps est un CloudEvent.
 * Réponses : SUCCESS (traité ou doublon), RETRY (erreur transitoire), DROP (message invalide,
 * envoyé en dead-letter).
 */
@Hidden
@RestController
public class EventController {

    private static final Logger LOG = LoggerFactory.getLogger(EventController.class);

    private final CustomerEventsHandler handler;

    public EventController(CustomerEventsHandler handler) {
        this.handler = handler;
    }

    @PostMapping(path = "/events/customer-deleted", consumes = "*/*")
    @SuppressWarnings("unchecked")
    public Map<String, String> customerDeleted(@RequestBody Map<String, Object> cloudEvent) {
        try {
            handler.onCustomerDeleted(String.valueOf(cloudEvent.get("id")), (Map<String, Object>) cloudEvent.get("data"));
            return Map.of("status", "SUCCESS");
        } catch (IllegalArgumentException | ClassCastException e) {
            LOG.error("Événement invalide, rejeté : {}", e.getMessage());
            return Map.of("status", "DROP");
        } catch (RuntimeException e) {
            LOG.warn("Erreur transitoire, nouvelle tentative demandée : {}", e.getMessage());
            return Map.of("status", "RETRY");
        }
    }
}
