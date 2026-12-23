"""Réception de TOUS les événements métier (un abonnement Dapr par topic, même route)."""
from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, Request
from prometheus_client import Counter
from starlette.concurrency import run_in_threadpool

from app.api.analytics import CACHE_KEY
from app.core.config import get_settings
from app.core.dapr import DaprClient
from app.core.db import get_session_factory
from app.core.idempotency import IdempotencyGuard
from app.services.projections import HANDLERS, topic_of

log = logging.getLogger(__name__)
router = APIRouter(prefix="/events", include_in_schema=False)

EVENTS_PROCESSED = Counter("crm_analytics_events_processed", "Événements intégrés aux vues", ["topic"])


def get_dapr() -> DaprClient:
    return DaprClient()


# Les traitements (SQLAlchemy, appels HTTP au sidecar, SMTP) sont synchrones : exécutés dans
# le pool de threads de Starlette pour ne pas bloquer la boucle d'événements d'uvicorn (sinon
# chaque événement reçu fige toutes les requêtes API et les sondes du pod).
@router.post("/ingest")
async def ingest(request: Request, dapr: DaprClient = Depends(get_dapr)):
    return await run_in_threadpool(process, await request.json(), dapr)


def process(cloud_event: dict, dapr: DaprClient) -> dict:
    event_id = str(cloud_event.get("id"))
    topic = topic_of(cloud_event)
    handler = HANDLERS.get(topic or "")
    data = cloud_event.get("data")
    if handler is None or not isinstance(data, dict):
        log.error("Événement non géré ou sans données, rejeté id=%s topic=%s", event_id, topic)
        return {"status": "DROP"}
    guard = IdempotencyGuard(dapr)
    try:
        if guard.already_processed(event_id):
            return {"status": "SUCCESS"}
        with get_session_factory()() as session, session.begin():
            handler(session, data)
        guard.mark_processed(event_id)
        dapr.delete_state(get_settings().dapr_statestore, CACHE_KEY)  # invalidation du cache
        EVENTS_PROCESSED.labels(topic).inc()
        return {"status": "SUCCESS"}
    except (KeyError, ValueError, TypeError) as exc:
        log.error("Événement invalide id=%s : %s", event_id, exc)
        return {"status": "DROP"}
    except Exception as exc:  # noqa: BLE001 - erreur transitoire : Dapr réessaiera
        log.warning("Erreur transitoire id=%s : %s", event_id, exc)
        return {"status": "RETRY"}
