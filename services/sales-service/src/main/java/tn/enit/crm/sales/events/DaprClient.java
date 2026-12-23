package tn.enit.crm.sales.events;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client minimal de l'API HTTP du sidecar Dapr ({@code localhost:3500}) : Pub/Sub, state store
 * et invocation de services. Le code métier ne connaît ni Kafka, ni RabbitMQ, ni Redis.
 */
@Component
public class DaprClient {

    private static final MediaType CLOUDEVENTS_JSON = MediaType.parseMediaType("application/cloudevents+json");

    private final RestClient http;

    public DaprClient(RestClient.Builder builder, @Value("${crm.dapr.base-url}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
    }

    /** Publie une enveloppe CloudEvent complète : Dapr conserve alors notre {@code id}. */
    public void publishCloudEvent(String pubsub, String topic, Map<String, Object> cloudEvent, String partitionKey,
                                  String traceparent) {
        http.post()
                .uri("/v1.0/publish/{pubsub}/{topic}?metadata.partitionKey={key}", pubsub, topic, partitionKey)
                .headers(h -> {
                    if (traceparent != null) {
                        h.set("traceparent", traceparent); // rattache la publication à la trace d'origine
                    }
                })
                .contentType(CLOUDEVENTS_JSON)
                .body(cloudEvent)
                .retrieve()
                .toBodilessEntity();
    }

    /** Lit une valeur du state store (absente : Optional vide). */
    public Optional<String> getState(String store, String key) {
        String body = http.get().uri("/v1.0/state/{store}/{key}", store, key)
                .retrieve()
                .body(String.class);
        return Optional.ofNullable(body).filter(b -> !b.isBlank());
    }

    /** Écrit une valeur dans le state store avec une durée de vie (TTL) en secondes. */
    public void saveState(String store, String key, Object value, long ttlSeconds) {
        var item = Map.of("key", key, "value", value,
                "metadata", Map.of("ttlInSeconds", String.valueOf(ttlSeconds)));
        http.post().uri("/v1.0/state/{store}", store)
                .contentType(MediaType.APPLICATION_JSON)
                .body(List.of(item))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Dapr service invocation : {@code GET /v1.0/invoke/<app-id>/method/<path>}. Dapr résout le
     * service (DNS Kubernetes ou mDNS), ajoute retries et traces. Le JWT de l'utilisateur est
     * propagé pour que le service appelé applique ses propres contrôles d'accès.
     */
    public <T> T invokeGet(String appId, String path, Class<T> type, String authorization) {
        return http.get().uri("/v1.0/invoke/{app}/method/" + path, appId)
                .headers(h -> {
                    if (authorization != null) {
                        h.set(HttpHeaders.AUTHORIZATION, authorization);
                    }
                })
                .retrieve()
                .body(type);
    }
}
