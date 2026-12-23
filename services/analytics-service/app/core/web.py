"""Briques communes de l'application FastAPI : trace id, santé, métriques Prometheus."""
from __future__ import annotations

from collections.abc import Callable

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from prometheus_fastapi_instrumentator import Instrumentator

from app.core.logging import trace_id_from_traceparent, trace_id_var


def install_common(app: FastAPI, readiness_check: Callable[[], bool]) -> None:
    @app.middleware("http")
    async def trace_id_middleware(request: Request, call_next):
        token = trace_id_var.set(trace_id_from_traceparent(request.headers.get("traceparent")))
        try:
            response = await call_next(request)
            response.headers["X-Trace-Id"] = trace_id_var.get() or ""
            return response
        finally:
            trace_id_var.reset(token)

    @app.get("/health/live", include_in_schema=False)
    async def live():
        """Liveness : le processus répond (sinon Kubernetes redémarre le conteneur).

        async : exécutée sur la boucle d'événements, elle ne passe pas par le pool de threads
        des handlers synchrones ; sous charge, ce pool saturé ferait échouer la sonde et
        Kubernetes redémarrerait un processus pourtant sain."""
        return {"status": "UP"}

    @app.get("/health/ready", include_in_schema=False)
    def ready():
        """Readiness : dépendances prêtes (sinon le pod est retiré du Service)."""
        ok = readiness_check()
        return JSONResponse({"status": "UP" if ok else "DOWN"}, status_code=200 if ok else 503)

    Instrumentator(excluded_handlers=["/health/.*", "/metrics"]).instrument(app).expose(
        app, endpoint="/metrics", include_in_schema=False)
