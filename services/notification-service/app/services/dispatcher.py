"""Traduction des événements métier (Kafka) en COMMANDES de notification (RabbitMQ).

Les commandes sont publiées sur le composant logique ``crm-notifications`` : la file de
travail découple la réception de l'événement de l'envoi (lent, susceptible d'échouer) et
sert de signal d'autoscaling (KEDA). L'id de commande est dérivé de l'id du CloudEvent :
une relivraison produit les mêmes commandes, que le worker dédoublonne.
"""
from __future__ import annotations

import logging
import uuid
from typing import Any

from app.core.config import get_settings
from app.core.dapr import DaprClient

log = logging.getLogger(__name__)

TOPIC_EMAIL = "notifications.email"
TOPIC_INAPP = "notifications.inapp"
_NAMESPACE = uuid.UUID("5b1d3c0e-6a8f-4c7e-9d2a-0c4f1e7b9a31")


def command_id(event_id: str, channel: str) -> str:
    return str(uuid.uuid5(_NAMESPACE, f"{event_id}:{channel}"))


class Dispatcher:
    def __init__(self, dapr: DaprClient) -> None:
        self.dapr = dapr
        self.pubsub = get_settings().dapr_pubsub_notifications

    def _user(self, user_id: int) -> dict[str, Any]:
        """E-mail du destinataire via Dapr service invocation (minimisation RGPD des événements)."""
        return self.dapr.invoke_get("auth-service", f"internal/v1/users/{int(user_id)}")

    def _send(self, event_id: str, template: str, user_id: int, email: str | None, variables: dict) -> None:
        if email:
            self.dapr.publish(self.pubsub, TOPIC_EMAIL, {
                "notificationId": command_id(event_id, "email"), "to": email, "template": template,
                "variables": variables, "causationId": event_id})
        self.dapr.publish(self.pubsub, TOPIC_INAPP, {
            "notificationId": command_id(event_id, "inapp"), "userId": int(user_id), "template": template,
            "variables": variables, "causationId": event_id})

    def on_user_created(self, event_id: str, data: dict[str, Any]) -> None:
        variables = {"fullName": data.get("fullName", ""), "role": data.get("role", "")}
        self._send(event_id, "WELCOME", data["userId"], data.get("email"), variables)

    def on_opportunity_won(self, event_id: str, data: dict[str, Any]) -> None:
        owner = self._user(data["ownerId"])
        variables = {k: data.get(k) for k in ("title", "customerName", "amount", "currency")}
        variables["fullName"] = owner.get("fullName", "")
        self._send(event_id, "OPPORTUNITY_WON", data["ownerId"], owner.get("email"), variables)

    def on_task_due(self, event_id: str, data: dict[str, Any]) -> None:
        assignee = self._user(data["assigneeId"])
        variables = {"title": data.get("title"), "dueAt": data.get("dueAt"), "fullName": assignee.get("fullName", "")}
        self._send(event_id, "TASK_DUE", data["assigneeId"], assignee.get("email"), variables)
