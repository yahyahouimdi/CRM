"""Outbox transactionnelle : écriture (dans la transaction métier) et relais vers Dapr."""
from __future__ import annotations

import json
import logging
from datetime import UTC
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.dapr import DaprClient
from app.models.entities import OutboxEvent, utcnow

log = logging.getLogger(__name__)


def add_event(session: Session, topic: str, subject: str, data: dict[str, Any]) -> OutboxEvent:
    """N'envoie rien sur le réseau : insère l'événement dans la transaction courante."""
    event = OutboxEvent(pubsub=get_settings().dapr_pubsub_events, topic=topic, subject=subject,
                        payload=json.dumps(data, default=str))
    session.add(event)
    return event


def to_cloud_event(event: OutboxEvent, source: str) -> dict[str, Any]:
    created = event.created_at if event.created_at.tzinfo else event.created_at.replace(tzinfo=UTC)
    return {
        "specversion": "1.0",
        "id": str(event.id),
        "source": source,
        "type": f"{event.topic}.v1",
        "subject": event.subject,
        "time": created.isoformat(),
        "datacontenttype": "application/json",
        "data": json.loads(event.payload),
    }


def relay_once(session: Session, dapr: DaprClient, batch_size: int = 50) -> int:
    """Publie un lot d'événements en attente. S'arrête au premier échec pour garder l'ordre."""
    query = select(OutboxEvent).where(OutboxEvent.published_at.is_(None)).order_by(OutboxEvent.created_at) \
        .limit(batch_size)
    if session.get_bind().dialect.name == "postgresql":
        query = query.with_for_update(skip_locked=True)  # plusieurs réplicas sans doublon
    published = 0
    source = get_settings().service_name
    for event in session.scalars(query):
        try:
            dapr.publish_cloud_event(event.pubsub, event.topic, to_cloud_event(event, source), event.subject)
        except Exception as exc:  # noqa: BLE001 - sidecar ou broker indisponible : on retentera
            event.attempts += 1
            log.warning("Publication impossible topic=%s id=%s tentative=%s : %s",
                        event.topic, event.id, event.attempts, exc)
            break
        event.published_at = utcnow()
        published += 1
        log.info("Événement publié topic=%s id=%s", event.topic, event.id)
    session.commit()
    return published
