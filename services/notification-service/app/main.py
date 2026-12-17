"""notification-service : e-mails (SMTP) et notifications in-app, avec déduplication."""
from __future__ import annotations

import httpx
from fastapi import FastAPI

from app.api import events, notifications
from app.core.config import get_settings
from app.core.logging import configure_logging
from app.core.problems import install_problem_handlers
from app.core.web import install_common

settings = get_settings()
configure_logging(settings.service_name, settings.log_level)


def sidecar_ready() -> bool:
    """Prêt quand le sidecar Dapr (seule dépendance directe : Redis, brokers via Dapr) répond."""
    try:
        return httpx.get(f"{settings.dapr_base_url}/v1.0/healthz", timeout=2).status_code < 300
    except httpx.HTTPError:
        return False


app = FastAPI(title="notification-service", version="1.0.0",
              description="Notifications du CRM : e-mails et in-app. Consomme user-created, opportunity-won, task-due.")
install_problem_handlers(app)
install_common(app, sidecar_ready)
app.include_router(notifications.router)
app.include_router(events.router)
