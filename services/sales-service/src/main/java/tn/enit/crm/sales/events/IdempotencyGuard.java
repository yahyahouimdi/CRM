package tn.enit.crm.sales.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Consommateur idempotent : la livraison des messages est « au moins une fois », un même
 * CloudEvent peut donc arriver deux fois. Son id est mémorisé dans Redis (state store Dapr)
 * APRÈS traitement réussi, avec un TTL égal à la rétention Kafka (7 jours).
 * Dapr préfixe les clés par l'app-id : chaque service a son propre espace de clés.
 */
@Component
public class IdempotencyGuard {

    static final long TTL_SECONDS = 7L * 24 * 3600;

    private final DaprClient dapr;
    private final String store;

    public IdempotencyGuard(DaprClient dapr, @Value("${crm.dapr.statestore}") String store) {
        this.dapr = dapr;
        this.store = store;
    }

    public boolean alreadyProcessed(String eventId) {
        return dapr.getState(store, key(eventId)).isPresent();
    }

    public void markProcessed(String eventId) {
        dapr.saveState(store, key(eventId), "1", TTL_SECONDS);
    }

    static String key(String eventId) {
        return "processed:" + eventId;
    }
}
