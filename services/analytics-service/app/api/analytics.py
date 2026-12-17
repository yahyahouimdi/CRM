"""API REST /api/v1/analytics : KPIs du tableau de bord, avec cache de lecture Redis (via Dapr)."""
from __future__ import annotations

import logging

from fastapi import APIRouter, Depends
from prometheus_client import Counter
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.dapr import DaprClient
from app.core.db import get_session
from app.core.security import CurrentUser, get_current_user
from app.services.kpis import compute_dashboard

log = logging.getLogger(__name__)
router = APIRouter(prefix="/api/v1/analytics", tags=["Analytique"])

CACHE_KEY = "dashboard:v1"
CACHE_LOOKUPS = Counter("crm_analytics_cache_lookups", "Accès au cache du tableau de bord", ["result"])


def get_dapr() -> DaprClient:
    return DaprClient()


@router.get("/dashboard", summary="KPIs : CA gagné, conversion, pipeline par étape, activité par commercial")
def dashboard(session: Session = Depends(get_session), dapr: DaprClient = Depends(get_dapr),
              _: CurrentUser = Depends(get_current_user)):
    settings = get_settings()
    try:
        cached, _etag = dapr.get_state(settings.dapr_statestore, CACHE_KEY)
        if cached:
            CACHE_LOOKUPS.labels("hit").inc()
            return {**cached, "cached": True}
    except Exception as exc:  # noqa: BLE001 - cache indisponible : on calcule quand même
        log.warning("Cache indisponible : %s", exc)
    CACHE_LOOKUPS.labels("miss").inc()
    result = compute_dashboard(session)
    try:
        dapr.save_state(settings.dapr_statestore, CACHE_KEY, result, ttl_seconds=settings.dashboard_cache_ttl_seconds)
    except Exception as exc:  # noqa: BLE001
        log.warning("Écriture du cache impossible : %s", exc)
    return {**result, "cached": False}
