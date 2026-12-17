"""Projections : mise à jour des vues locales à partir de chaque événement métier."""
from __future__ import annotations

import logging
from collections.abc import Callable
from datetime import UTC, datetime
from decimal import Decimal
from typing import Any

from sqlalchemy import delete
from sqlalchemy.orm import Session

from app.models.entities import CustomerView, LeadView, OpportunityView, TaskDueView, UserView, utcnow

log = logging.getLogger(__name__)


def _ts(value: Any) -> datetime:
    if not value:
        return utcnow()
    parsed = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=UTC)


def user_created(s: Session, d: dict) -> None:
    s.merge(UserView(user_id=int(d["userId"]), full_name=d.get("fullName", ""), role=d.get("role", "")))


def customer_changed(s: Session, d: dict) -> None:
    s.merge(CustomerView(customer_id=int(d["customerId"]), name=d["name"], industry=d.get("industry"),
                         city=d.get("city"), owner_id=int(d["ownerId"])))


def customer_deleted(s: Session, d: dict) -> None:
    """Droit à l'oubli : la copie locale du client est supprimée ; les agrégats anonymes restent."""
    s.execute(delete(CustomerView).where(CustomerView.customer_id == int(d["customerId"])))


def lead_created(s: Session, d: dict) -> None:
    s.merge(LeadView(lead_id=int(d["leadId"]), owner_id=int(d["ownerId"]), source=d.get("source", "OTHER"),
                     created_at=_ts(d.get("occurredAt"))))


def _opportunity(s: Session, d: dict, stage: str) -> None:
    """Ordre garanti par agrégat seulement : on ignore un événement plus ancien que l'état connu."""
    occurred = _ts(d.get("occurredAt"))
    current = s.get(OpportunityView, int(d["opportunityId"]))
    if current is not None:
        last = current.last_event_at if current.last_event_at.tzinfo else current.last_event_at.replace(tzinfo=UTC)
        if occurred < last:
            log.info("Événement obsolète ignoré pour l'opportunité %s", d["opportunityId"])
            return
    s.merge(OpportunityView(opportunity_id=int(d["opportunityId"]), customer_id=int(d["customerId"]),
                            owner_id=int(d["ownerId"]), stage=stage, amount=Decimal(str(d.get("amount", 0))),
                            currency=d.get("currency") or "TND", last_event_at=occurred))


def stage_changed(s: Session, d: dict) -> None:
    _opportunity(s, d, d["toStage"])


def opportunity_won(s: Session, d: dict) -> None:
    _opportunity(s, d, "WON")


def opportunity_lost(s: Session, d: dict) -> None:
    _opportunity(s, d, "LOST")


def task_due(s: Session, d: dict) -> None:
    s.merge(TaskDueView(activity_id=int(d["activityId"]), assignee_id=int(d["assigneeId"]),
                        due_at=_ts(d.get("dueAt"))))


HANDLERS: dict[str, Callable[[Session, dict], None]] = {
    "crm.auth.user-created": user_created,
    "crm.customer.created": customer_changed,
    "crm.customer.updated": customer_changed,
    "crm.customer.deleted": customer_deleted,
    "crm.sales.lead-created": lead_created,
    "crm.sales.opportunity-stage-changed": stage_changed,
    "crm.sales.opportunity-won": opportunity_won,
    "crm.sales.opportunity-lost": opportunity_lost,
    "crm.activity.task-due": task_due,
}


def topic_of(cloud_event: dict) -> str | None:
    """Le topic Dapr, sinon le type CloudEvent sans suffixe de version (.v1)."""
    topic = cloud_event.get("topic")
    if topic in HANDLERS:
        return topic
    event_type = str(cloud_event.get("type", ""))
    return event_type.rsplit(".v", 1)[0] if ".v" in event_type else event_type
