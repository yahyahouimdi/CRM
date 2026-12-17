"""Configuration (variables d'environnement), validée par pydantic-settings."""
from __future__ import annotations

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=None, extra="ignore")

    service_name: str = "analytics-service"
    log_level: str = "INFO"
    database_url: str = "postgresql+psycopg://analytics:analytics@localhost:5432/analytics_db"

    dapr_http_port: int = 3500
    dapr_statestore: str = "statestore-redis"

    jwt_issuer: str = "crm-auth"
    jwt_audience: str = "crm"
    jwt_jwks_uri: str = "http://localhost:3500/v1.0/invoke/auth-service/method/.well-known/jwks.json"

    dashboard_cache_ttl_seconds: int = 30

    @property
    def dapr_base_url(self) -> str:
        return f"http://localhost:{self.dapr_http_port}"


@lru_cache
def get_settings() -> Settings:
    return Settings()
