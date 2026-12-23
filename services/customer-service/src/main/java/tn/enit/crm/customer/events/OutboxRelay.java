package tn.enit.crm.customer.events;

import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Relais de l'outbox : publie via Dapr les événements écrits par le code métier, puis les
 * marque publiés. En cas d'échec (sidecar ou broker indisponible), la ligne reste en attente
 * et sera retentée au tour suivant : aucun événement n'est perdu (livraison « au moins une fois »).
 */
@Component
@ConditionalOnProperty(name = "crm.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final DaprClient dapr;
    private final ObjectMapper mapper;
    private final String source;
    private final int batchSize;

    public OutboxRelay(OutboxRepository outbox, DaprClient dapr, ObjectMapper mapper,
                       @Value("${spring.application.name}") String source,
                       @Value("${crm.outbox.batch-size:50}") int batchSize) {
        this.outbox = outbox;
        this.dapr = dapr;
        this.mapper = mapper;
        this.source = source;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${crm.outbox.interval:1000}")
    @Transactional
    public void relay() {
        for (OutboxEvent event : outbox.lockNextBatch(batchSize)) {
            try {
                dapr.publishCloudEvent(event.getPubsub(), event.getTopic(), toCloudEvent(event), event.getSubject(),
                        event.getTraceparent());
                event.markPublished();
                LOG.info("Événement publié topic={} id={}", event.getTopic(), event.getId());
            } catch (RuntimeException e) {
                event.markFailed();
                LOG.warn("Publication impossible topic={} id={} tentative={} : {}",
                        event.getTopic(), event.getId(), event.getAttempts(), e.getMessage());
                // On s'arrête pour préserver l'ordre : les suivants attendront le prochain tour.
                return;
            }
        }
    }

    Map<String, Object> toCloudEvent(OutboxEvent event) {
        Map<String, Object> ce = new LinkedHashMap<>();
        ce.put("specversion", "1.0");
        ce.put("id", event.getId().toString());
        ce.put("source", source);
        ce.put("type", event.getTopic() + ".v1");
        ce.put("subject", event.getSubject());
        ce.put("time", event.getCreatedAt().atOffset(ZoneOffset.UTC).toString());
        ce.put("datacontenttype", "application/json");
        ce.put("data", mapper.readTree(event.getPayload()));
        return ce;
    }
}
