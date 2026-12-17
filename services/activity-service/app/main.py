"""activity-service : tâches, appels, rendez-vous, notes et rappels d'échéance."""
from __future__ import annotations

import asyncio
import logging
from contextlib import asynccontextmanager, suppress

from fastapi import FastAPI

from app.api import activities, events
from app.core.config import get_settings
from app.core.dapr import DaprClient
from app.core.db import database_ready, get_session_factory
from app.core.logging import configure_logging
from app.core.problems import install_problem_handlers
from app.core.web import install_common
from app.services import outbox
from app.services.activities import emit_due_reminders

settings = get_settings()
configure_logging(settings.service_name, settings.log_level)
log = logging.getLogger(__name__)


async def _periodic(name: str, interval: float, job) -> None:
    """Exécute une tâche de fond synchrone (accès BDD) dans un thread, en boucle."""
    while True:
        try:
            await asyncio.to_thread(job)
        except Exception as exc:  # noqa: BLE001 - la boucle ne doit jamais s'arrêter
            log.warning("Tâche de fond %s en échec : %s", name, exc)
        await asyncio.sleep(interval)


def _relay_outbox() -> None:
    with get_session_factory()() as session:
        outbox.relay_once(session, DaprClient())


def _reminders() -> None:
    with get_session_factory()() as session:
        emit_due_reminders(session)


@asynccontextmanager
async def lifespan(_: FastAPI):
    tasks = []
    if settings.background_jobs_enabled:
        tasks = [asyncio.create_task(_periodic("outbox", settings.outbox_interval_seconds, _relay_outbox)),
                 asyncio.create_task(_periodic("rappels", settings.reminder_interval_seconds, _reminders))]
    yield
    for task in tasks:
        task.cancel()
        with suppress(asyncio.CancelledError):
            await task


app = FastAPI(title="activity-service", version="1.0.0", lifespan=lifespan,
              description="Activités du CRM : tâches, appels, rendez-vous, notes. Publie crm.activity.task-due.")
install_problem_handlers(app)
install_common(app, database_ready)
app.include_router(activities.router)
app.include_router(events.router)
