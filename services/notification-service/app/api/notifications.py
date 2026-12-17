"""API REST /api/v1/notifications : notifications in-app de l'utilisateur connecté."""
from __future__ import annotations

from fastapi import APIRouter, Depends

from app.core.dapr import DaprClient
from app.core.problems import NotFoundError
from app.core.security import CurrentUser, get_current_user
from app.services.workers import InAppStore

router = APIRouter(prefix="/api/v1/notifications", tags=["Notifications"])


def get_store() -> InAppStore:
    return InAppStore(DaprClient())


@router.get("", summary="Mes notifications (les plus récentes d'abord)")
def my_notifications(user: CurrentUser = Depends(get_current_user), store: InAppStore = Depends(get_store)):
    return store.list(user.id)


@router.get("/unread-count")
def unread_count(user: CurrentUser = Depends(get_current_user), store: InAppStore = Depends(get_store)):
    return {"unread": sum(1 for n in store.list(user.id) if not n.get("read"))}


@router.post("/{notification_id}/read", status_code=204)
def mark_read(notification_id: str, user: CurrentUser = Depends(get_current_user),
              store: InAppStore = Depends(get_store)):
    if not store.mark_read(user.id, notification_id):
        raise NotFoundError(f"Notification {notification_id} introuvable")
