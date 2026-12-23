-- Journal d'audit des accès aux données clients (RGPD art. 30 / ISO 27001 A.8.15) :
-- QUI (utilisateur, rôles), QUOI (action, ressource), QUAND, avec quel résultat.
-- Aucune donnée personnelle du client n'y est copiée : seulement son identifiant.
CREATE TABLE audit_log (
    id            BIGSERIAL PRIMARY KEY,
    occurred_at   TIMESTAMPTZ  NOT NULL,
    actor_id      BIGINT,
    actor_name    VARCHAR(160),
    actor_roles   VARCHAR(120),
    action        VARCHAR(30)  NOT NULL,
    resource_type VARCHAR(30)  NOT NULL,
    resource_id   BIGINT,
    http_method   VARCHAR(10)  NOT NULL,
    http_status   INT          NOT NULL,
    trace_id      VARCHAR(32)
);
CREATE INDEX idx_audit_resource ON audit_log (resource_type, resource_id, occurred_at DESC);
CREATE INDEX idx_audit_actor ON audit_log (actor_id, occurred_at DESC);
