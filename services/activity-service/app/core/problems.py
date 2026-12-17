"""Gestion d'erreurs uniforme au format RFC 7807 (application/problem+json)."""
from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

TYPE_BASE = "https://crm.local/problems/"


class ProblemError(Exception):
    def __init__(self, status: int, type_: str, title: str, detail: str) -> None:
        super().__init__(detail)
        self.status, self.type, self.title, self.detail = status, type_, title, detail


class NotFoundError(ProblemError):
    def __init__(self, detail: str) -> None:
        super().__init__(404, "not-found", "Ressource introuvable", detail)


class ConflictError(ProblemError):
    def __init__(self, detail: str) -> None:
        super().__init__(409, "business-rule", "Règle métier non respectée", detail)


def problem(status: int, type_: str, title: str, detail: str, instance: str, **extra) -> JSONResponse:
    body = {"type": TYPE_BASE + type_, "title": title, "status": status, "detail": detail, "instance": instance}
    body.update(extra)
    return JSONResponse(body, status_code=status, media_type="application/problem+json")


def install_problem_handlers(app: FastAPI) -> None:
    @app.exception_handler(ProblemError)
    async def _problem(request: Request, exc: ProblemError):
        return problem(exc.status, exc.type, exc.title, exc.detail, request.url.path)

    @app.exception_handler(RequestValidationError)
    async def _validation(request: Request, exc: RequestValidationError):
        errors = {".".join(str(p) for p in e["loc"][1:]) or "body": e["msg"] for e in exc.errors()}
        return problem(400, "validation", "Données invalides", "Un ou plusieurs champs sont invalides",
                       request.url.path, errors=errors)

    @app.exception_handler(StarletteHTTPException)
    async def _http(request: Request, exc: StarletteHTTPException):
        titles = {401: "Non authentifié", 403: "Accès refusé", 404: "Ressource introuvable"}
        response = problem(exc.status_code, "http-" + str(exc.status_code), titles.get(exc.status_code, "Erreur"),
                           str(exc.detail), request.url.path)
        if exc.headers:
            response.headers.update(exc.headers)
        return response
