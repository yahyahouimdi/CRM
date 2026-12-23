"""Réception des événements livrés par le sidecar Dapr (abonnements déclaratifs).

Le corps est un CloudEvent. Réponses : SUCCESS (traité ou doublon), RETRY (erreur
transitoire), DROP (message invalide, envoyé en dead-letter).
"""
from __future__ import annotations

import logging
from collections.abc import Callable
from typing import Any

from fastapi import APIRouter, Depends, Request
from sqlalchemy.orm import Session
from starlette.concurrency import run_in_threadpool

from app.core.dapr import DaprClient
from app.core.db import get_session_factory
from app.core.idempotency import IdempotencyGuard
from app.services import activities as service

log = logging.getLogger(__name__)
router = APIRouter(prefix="/events", include_in_schema=False)

# Les traitements (SQLAlchemy, appels HTTP au sidecar, SMTP) sont synchrones : exécutés dans
# le pool de threads de Starlette pour ne pas bloquer la boucle d'événements d'uvicorn (sinon
# chaque événement reçu fige toutes les requêtes API et les sondes du pod).


def get_guard() -> IdempotencyGuard:
    return IdempotencyGuard(DaprClient())


def handle(cloud_event: dict[str, Any], guard: IdempotencyGuard, action: Callable[[Session, dict], Any]) -> dict:
    event_id = str(cloud_event.get("id"))
    data = cloud_event.get("data")
    if not isinstance(data, dict):
        log.error("CloudEvent sans data, rejeté id=%s", event_id)
        return {"status": "DROP"}
    try:
        if guard.already_processed(event_id):
            log.info("Événement déjà traité, ignoré id=%s", event_id)
            return {"status": "SUCCESS"}
        with get_session_factory()() as session, session.begin():
            action(session, data)
        guard.mark_processed(event_id)
        return {"status": "SUCCESS"}
    except (KeyError, ValueError, TypeError) as exc:
        log.error("Événement invalide id=%s : %s", event_id, exc)
        return {"status": "DROP"}
    except Exception as exc:  # noqa: BLE001 - erreur transitoire (BDD, sidecar) : Dapr réessaiera
        log.warning("Erreur transitoire id=%s : %s", event_id, exc)
        return {"status": "RETRY"}


@router.post("/opportunity-won")
async def opportunity_won(request: Request, guard: IdempotencyGuard = Depends(get_guard)):
    return await run_in_threadpool(handle, await request.json(), guard, service.on_opportunity_won)


@router.post("/customer-deleted")
async def customer_deleted(request: Request, guard: IdempotencyGuard = Depends(get_guard)):
    return await run_in_threadpool(handle, await request.json(), guard, service.on_customer_deleted)
