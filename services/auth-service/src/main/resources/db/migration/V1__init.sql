-- Schéma d'auth-service (base auth_db, propriété exclusive de ce service)
CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    full_name     VARCHAR(120) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('ADMIN', 'MANAGER', 'COMMERCIAL')),
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Transactional outbox (ADR 0007)
CREATE TABLE outbox (
    id           UUID PRIMARY KEY,
    pubsub       VARCHAR(100) NOT NULL,
    topic        VARCHAR(200) NOT NULL,
    subject      VARCHAR(200) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT          NOT NULL DEFAULT 0
);
CREATE INDEX idx_outbox_pending ON outbox (created_at) WHERE published_at IS NULL;
