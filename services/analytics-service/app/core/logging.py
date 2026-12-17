"""Logs JSON structurés (une ligne = un objet JSON, lisible par Loki).

- ``trace_id`` : identifiant de corrélation extrait de l'en-tête W3C ``traceparent``
  propagé par Envoy (Istio) et par Dapr.
- RGPD : masquage des e-mails, téléphones et adresses IP dans les messages.
"""
from __future__ import annotations

import contextvars
import json
import logging
import re
import sys
import uuid
from datetime import UTC, datetime

trace_id_var: contextvars.ContextVar[str | None] = contextvars.ContextVar("trace_id", default=None)

_MASKS = [
    (re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"), "***@***"),
    (re.compile(r"\+\d{1,3}[ .-]?\d[\d .-]{6,13}\d"), "***TEL***"),
    (re.compile(r"\b\d{2}[ .]\d{3}[ .]\d{3}\b"), "***TEL***"),
    (re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b"), "***IP***"),
]


def mask_pii(text: str) -> str:
    """Remplace les données personnelles (e-mail, téléphone, IP) par un masque."""
    for pattern, replacement in _MASKS:
        text = pattern.sub(replacement, text)
    return text


def trace_id_from_traceparent(header: str | None) -> str:
    """Format traceparent : version-traceid(32 hex)-spanid(16 hex)-flags."""
    if header:
        parts = header.split("-")
        if len(parts) == 4 and len(parts[1]) == 32:
            return parts[1]
    return uuid.uuid4().hex


class JsonFormatter(logging.Formatter):
    def __init__(self, service: str) -> None:
        super().__init__()
        self.service = service

    def format(self, record: logging.LogRecord) -> str:
        entry = {
            "@timestamp": datetime.fromtimestamp(record.created, UTC).isoformat(),
            "level": record.levelname,
            "service": self.service,
            "logger": record.name,
            "message": mask_pii(record.getMessage()),
        }
        trace_id = trace_id_var.get()
        if trace_id:
            entry["trace_id"] = trace_id
        if record.exc_info:
            entry["stack_trace"] = mask_pii(self.formatException(record.exc_info))
        return json.dumps(entry, ensure_ascii=False)


def configure_logging(service: str, level: str = "INFO") -> None:
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(JsonFormatter(service))
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(level)
    for noisy in ("uvicorn.access", "httpx"):
        logging.getLogger(noisy).setLevel(logging.WARNING)
    for name in ("uvicorn", "uvicorn.error"):
        logging.getLogger(name).handlers[:] = []
        logging.getLogger(name).propagate = True
