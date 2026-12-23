package tn.enit.crm.customer.events;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Point d'entrée du code métier pour émettre un événement. N'envoie RIEN sur le réseau :
 * l'événement est inséré dans l'outbox, dans la transaction métier en cours (MANDATORY).
 */
@Component
public class EventPublisher {

    private final OutboxRepository outbox;
    private final ObjectMapper mapper;
    private final String pubsub;

    public EventPublisher(OutboxRepository outbox, ObjectMapper mapper,
                          @Value("${crm.dapr.pubsub}") String pubsub) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.pubsub = pubsub;
    }

    /**
     * @param topic   topic métier, ex. {@code crm.auth.user-created}
     * @param subject agrégat concerné, ex. {@code user/42} (clé de partition Kafka)
     * @param data    charge utile (sérialisée en JSON)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(String topic, String subject, Object data) {
        outbox.save(new OutboxEvent(pubsub, topic, subject, mapper.writeValueAsString(data),
                org.slf4j.MDC.get("traceparent")));
    }
}
