"""Réception des messages livrés par le sidecar Dapr (abonnements déclaratifs).

- ``/events/user-created``, ``/events/opportunity-won``, ``/events/task-due`` : événements
  métier (composant ``crm-events``, Kafka) → commandes de notification.
- ``/events/notifications-email``, ``/events/notifications-inapp`` : commandes (composant
  ``crm-notifications``, RabbitMQ par défaut) → envoi effectif.
"""
from __future__ import annotations

import logging
from collections.abc import Callable
from typing import Any

from fastapi import APIRouter, Depends, Request
from starlette.concurrency import run_in_threadpool

from app.core.dapr import DaprClient
from app.core.idempotency import IdempotencyGuard
from app.services.dispatcher import Dispatcher
from app.services.workers import InAppStore, send_email

log = logging.getLogger(__name__)
router = APIRouter(prefix="/events", include_in_schema=False)

# Les traitements (SQLAlchemy, appels HTTP au sidecar, SMTP) sont synchrones : exécutés dans
# le pool de threads de Starlette pour ne pas bloquer la boucle d'événements d'uvicorn (sinon
# chaque événement reçu fige toutes les requêtes API et les sondes du pod).


class Components:
    def __init__(self, dapr: DaprClient) -> None:
        self.guard = IdempotencyGuard(dapr)
        self.dispatcher = Dispatcher(dapr)
        self.inapp = InAppStore(dapr)
        self.send_email: Callable[[dict], None] = send_email


def get_components() -> Components:
    return Components(DaprClient())


def handle(key: str, data: Any, guard: IdempotencyGuard, action: Callable[[dict], None]) -> dict:
    if not isinstance(data, dict):
        log.error("Message sans données, rejeté key=%s", key)
        return {"status": "DROP"}
    try:
        if guard.already_processed(key):
            log.info("Message déjà traité, ignoré key=%s", key)
            return {"status": "SUCCESS"}
        action(data)
        guard.mark_processed(key)
        return {"status": "SUCCESS"}
    except (KeyError, ValueError, TypeError) as exc:
        log.error("Message invalide key=%s : %s", key, exc)
        return {"status": "DROP"}
    except Exception as exc:  # noqa: BLE001 - SMTP, sidecar... : nouvelle tentative (puis DLQ)
        log.warning("Erreur transitoire key=%s : %s", key, exc)
        return {"status": "RETRY"}


async def _event(request: Request, c: Components, method_name: str) -> dict:
    ce = await request.json()
    event_id = str(ce.get("id"))
    action = lambda data: getattr(c.dispatcher, method_name)(event_id, data)  # noqa: E731
    return await run_in_threadpool(handle, event_id, ce.get("data"), c.guard, action)


@router.post("/user-created")
async def user_created(request: Request, c: Components = Depends(get_components)):
    return await _event(request, c, "on_user_created")


@router.post("/opportunity-won")
async def opportunity_won(request: Request, c: Components = Depends(get_components)):
    return await _event(request, c, "on_opportunity_won")


@router.post("/task-due")
async def task_due(request: Request, c: Components = Depends(get_components)):
    return await _event(request, c, "on_task_due")


def _command_key(data: Any) -> str:
    return f"notif:{data.get('notificationId')}" if isinstance(data, dict) else "notif:invalid"


@router.post("/notifications-email")
async def email_command(request: Request, c: Components = Depends(get_components)):
    data = (await request.json()).get("data")
    return await run_in_threadpool(handle, _command_key(data), data, c.guard, c.send_email)


@router.post("/notifications-inapp")
async def inapp_command(request: Request, c: Components = Depends(get_components)):
    data = (await request.json()).get("data")
    return await run_in_threadpool(handle, _command_key(data), data, c.guard, c.inapp.add)
