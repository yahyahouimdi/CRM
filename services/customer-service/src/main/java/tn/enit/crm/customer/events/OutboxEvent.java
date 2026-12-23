package tn.enit.crm.customer.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Ligne de la table outbox (pattern « transactional outbox », ADR 0007).
 * Elle est écrite dans la MÊME transaction que la modification métier, puis publiée
 * par {@link OutboxRelay}. Son {@code id} devient l'id du CloudEvent (clé d'idempotence).
 */
@Entity
@Table(name = "outbox")
public class OutboxEvent {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String pubsub;

    @Column(nullable = false)
    private String topic;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    /** Contexte de trace W3C de la requête d'origine (null hors requête HTTP). */
    @Column(length = 55)
    private String traceparent;

    protected OutboxEvent() {
    }

    public OutboxEvent(String pubsub, String topic, String subject, String payload) {
        this.id = UUID.randomUUID();
        this.pubsub = pubsub;
        this.topic = topic;
        this.subject = subject;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public OutboxEvent(String pubsub, String topic, String subject, String payload, String traceparent) {
        this(pubsub, topic, subject, payload);
        this.traceparent = traceparent;
    }

    public String getTraceparent() {
        return traceparent;
    }

    public UUID getId() {
        return id;
    }

    public String getPubsub() {
        return pubsub;
    }

    public String getTopic() {
        return topic;
    }

    public String getSubject() {
        return subject;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public void markPublished() {
        this.publishedAt = Instant.now();
    }

    public void markFailed() {
        this.attempts++;
    }
}
