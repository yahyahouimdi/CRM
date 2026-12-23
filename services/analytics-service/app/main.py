"""analytics-service : agrégation des événements métier et KPIs du tableau de bord."""
from __future__ import annotations

from fastapi import FastAPI
from prometheus_client import REGISTRY

from app.api import analytics, events
from app.core.config import get_settings
from app.core.db import database_ready, get_session_factory
from app.core.logging import configure_logging
from app.core.problems import install_problem_handlers
from app.core.web import install_common
from app.services.business_metrics import PipelineCollector

settings = get_settings()
configure_logging(settings.service_name, settings.log_level)

app = FastAPI(title="analytics-service", version="1.0.0",
              description="KPIs du CRM, calculés à partir des événements Kafka (vue CQRS locale).")
install_problem_handlers(app)
install_common(app, database_ready)
app.include_router(analytics.router)
app.include_router(events.router)
# Jauges métier recalculées à chaque collecte Prometheus (pipeline, CA gagné, conversion)
REGISTRY.register(PipelineCollector(lambda: get_session_factory()()))
