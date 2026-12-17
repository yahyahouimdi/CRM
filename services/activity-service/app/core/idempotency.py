"""Consommateur idempotent : l'id du CloudEvent est mémorisé dans Redis (state store Dapr).

La livraison est « au moins une fois » : un même message peut arriver plusieurs fois.
La clé est écrite APRÈS un traitement réussi, avec un TTL égal à la rétention Kafka.
Dapr préfixe les clés par l'app-id : chaque service a son propre espace de clés.
"""
from __future__ import annotations

from app.core.config import get_settings
from app.core.dapr import DaprClient

TTL_SECONDS = 7 * 24 * 3600


class IdempotencyGuard:
    def __init__(self, dapr: DaprClient, store: str | None = None) -> None:
        self.dapr = dapr
        self.store = store or get_settings().dapr_statestore

    def already_processed(self, event_id: str) -> bool:
        value, _ = self.dapr.get_state(self.store, f"processed:{event_id}")
        return value is not None

    def mark_processed(self, event_id: str) -> None:
        self.dapr.save_state(self.store, f"processed:{event_id}", "1", ttl_seconds=TTL_SECONDS)
