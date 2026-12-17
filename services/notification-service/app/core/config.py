"""Configuration (variables d'environnement), validée par pydantic-settings."""
from __future__ import annotations

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=None, extra="ignore")

    service_name: str = "notification-service"
    log_level: str = "INFO"

    dapr_http_port: int = 3500
    dapr_pubsub_events: str = "crm-events"
    # Nom LOGIQUE du composant des files de notification : RabbitMQ, Redis ou AWS SQS selon le
    # YAML appliqué (scripts/switch-broker.sh). Le code ne change jamais.
    dapr_pubsub_notifications: str = "crm-notifications"
    dapr_statestore: str = "statestore-redis"

    jwt_issuer: str = "crm-auth"
    jwt_audience: str = "crm"
    jwt_jwks_uri: str = "http://localhost:3500/v1.0/invoke/auth-service/method/.well-known/jwks.json"

    smtp_host: str = "localhost"
    smtp_port: int = 1025
    smtp_from: str = "CRM <no-reply@crm.local>"
    smtp_timeout_seconds: float = 10.0
    frontend_url: str = "http://localhost:3000"
    inapp_max_per_user: int = 50

    @property
    def dapr_base_url(self) -> str:
        return f"http://localhost:{self.dapr_http_port}"


@lru_cache
def get_settings() -> Settings:
    return Settings()
