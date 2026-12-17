"""Workers : exécution des commandes de notification (e-mail SMTP, in-app dans Redis)."""
from __future__ import annotations

import logging
import smtplib
from datetime import UTC, datetime
from email.message import EmailMessage
from typing import Any

from prometheus_client import Counter

from app.core.config import get_settings
from app.core.dapr import DaprClient
from app.services.templates import inapp_text, render

log = logging.getLogger(__name__)

# Métrique métier : crm_notifications_sent_total{channel, template}
NOTIFICATIONS_SENT = Counter("crm_notifications_sent", "Notifications envoyées", ["channel", "template"])


def send_email(command: dict[str, Any]) -> None:
    settings = get_settings()
    subject, body = render(command["template"], command.get("variables", {}))
    message = EmailMessage()
    message["From"] = settings.smtp_from
    message["To"] = command["to"]
    message["Subject"] = subject
    message["X-Notification-Id"] = command["notificationId"]
    message.set_content(body)
    with smtplib.SMTP(settings.smtp_host, settings.smtp_port, timeout=settings.smtp_timeout_seconds) as smtp:
        smtp.send_message(message)
    NOTIFICATIONS_SENT.labels("email", command["template"]).inc()
    log.info("E-mail %s envoyé à %s", command["template"], command["to"])  # adresse masquée dans les logs


class InAppStore:
    """Notifications in-app, stockées dans le state store Redis (une liste par utilisateur).

    Écriture avec concurrence optimiste (ETag) : plusieurs réplicas peuvent écrire en même temps.
    """

    def __init__(self, dapr: DaprClient) -> None:
        self.dapr = dapr
        self.store = get_settings().dapr_statestore

    @staticmethod
    def key(user_id: int) -> str:
        return f"inapp:{int(user_id)}"

    def list(self, user_id: int) -> list[dict[str, Any]]:
        value, _ = self.dapr.get_state(self.store, self.key(user_id))
        return list(value or [])

    def _update(self, user_id: int, change) -> None:
        for attempt in range(5):
            value, etag = self.dapr.get_state(self.store, self.key(user_id))
            items = change(list(value or []))
            try:
                self.dapr.save_state(self.store, self.key(user_id), items, etag=etag)
                return
            except Exception:  # noqa: BLE001 - conflit d'ETag : on relit et on réessaie
                if attempt == 4:
                    raise

    def add(self, command: dict[str, Any]) -> None:
        title, message, link = inapp_text(command["template"], command.get("variables", {}))
        entry = {"id": command["notificationId"], "title": title, "message": message, "link": link,
                 "read": False, "createdAt": datetime.now(UTC).isoformat()}
        limit = get_settings().inapp_max_per_user

        def change(items):
            if any(i["id"] == entry["id"] for i in items):
                return items  # déjà présente (relivraison)
            return ([entry, *items])[:limit]

        self._update(command["userId"], change)
        NOTIFICATIONS_SENT.labels("inapp", command["template"]).inc()

    def mark_read(self, user_id: int, notification_id: str) -> bool:
        found = {"value": False}

        def change(items):
            for item in items:
                if item["id"] == notification_id:
                    item["read"] = True
                    found["value"] = True
            return items

        self._update(user_id, change)
        return found["value"]
