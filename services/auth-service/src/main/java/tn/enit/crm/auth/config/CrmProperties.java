package tn.enit.crm.auth.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration applicative (préfixe {@code crm}). Les valeurs sensibles (clé privée,
 * mots de passe du seed) viennent de variables d'environnement alimentées par des Secrets.
 */
@ConfigurationProperties(prefix = "crm")
public record CrmProperties(Jwt jwt, Seed seed, Dapr dapr, Outbox outbox) {

    /** Paramètres des jetons JWT. {@code privateKey} vide : clé éphémère générée (dev uniquement). */
    public record Jwt(String issuer, String audience, Duration ttl, String privateKey) { }

    /** Comptes de démonstration créés au premier démarrage si la base est vide. */
    public record Seed(boolean enabled, String adminEmail, String adminPassword, String demoPassword) { }

    /** Sidecar Dapr : URL de l'API HTTP et noms logiques des composants. */
    public record Dapr(String baseUrl, String pubsub, String statestore) { }

    /** Relais de la table outbox. */
    public record Outbox(boolean relayEnabled, int batchSize) { }
}
