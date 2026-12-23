"""API REST /api/v1/analytics : KPIs du tableau de bord, avec cache de lecture Redis (via Dapr)."""
from __future__ import annotations

import logging
import threading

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
# « Single flight » : après une invalidation, un seul thread par pod recalcule les KPIs ; les
# requêtes concurrentes attendent puis lisent le cache (sinon N calculs simultanés identiques).
_RECOMPUTE_LOCK = threading.Lock()
CACHE_LOOKUPS = Counter("crm_analytics_cache_lookups", "Accès au cache du tableau de bord", ["result"])


def get_dapr() -> DaprClient:
    return DaprClient()


@router.get("/dashboard", summary="KPIs : CA gagné, conversion, pipeline par étape, activité par commercial")
def dashboard(session: Session = Depends(get_session), dapr: DaprClient = Depends(get_dapr),
              _: CurrentUser = Depends(get_current_user)):
    cached = _read_cache(dapr)
    if cached:
        CACHE_LOOKUPS.labels("hit").inc()
        return {**cached, "cached": True}
    with _RECOMPUTE_LOCK:
        cached = _read_cache(dapr)  # calculé entre-temps par un autre thread ?
        if cached:
            CACHE_LOOKUPS.labels("hit").inc()
            return {**cached, "cached": True}
        CACHE_LOOKUPS.labels("miss").inc()
        result = compute_dashboard(session)
        try:
            dapr.save_state(get_settings().dapr_statestore, CACHE_KEY, result,
                            ttl_seconds=get_settings().dashboard_cache_ttl_seconds)
        except Exception as exc:  # noqa: BLE001
            log.warning("Écriture du cache impossible : %s", exc)
    return {**result, "cached": False}


def _read_cache(dapr: DaprClient) -> dict | None:
    try:
        cached, _etag = dapr.get_state(get_settings().dapr_statestore, CACHE_KEY)
        return cached or None
    except Exception as exc:  # noqa: BLE001 - cache indisponible : on calcule quand même
        log.warning("Cache indisponible : %s", exc)
        return None
