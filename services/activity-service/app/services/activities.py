"""Logique métier des activités (tâches, appels, rendez-vous, notes)."""
from __future__ import annotations

import logging
from datetime import datetime, timedelta
from typing import Any

from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.problems import ConflictError, NotFoundError
from app.core.security import CurrentUser
from app.models.entities import Activity, utcnow
from app.models.schemas import ActivityCreate, ActivityUpdate
from app.services import outbox

log = logging.getLogger(__name__)

TOPIC_TASK_DUE = "crm.activity.task-due"
REMINDABLE_TYPES = ("TASK", "CALL", "MEETING")


def list_activities(session: Session, owner_id: int | None = None, customer_id: int | None = None,
                    opportunity_id: int | None = None, completed: bool | None = None,
                    page: int = 0, size: int = 50) -> list[Activity]:
    query = select(Activity)
    if owner_id is not None:
        query = query.where(Activity.owner_id == owner_id)
    if customer_id is not None:
        query = query.where(Activity.customer_id == customer_id)
    if opportunity_id is not None:
        query = query.where(Activity.opportunity_id == opportunity_id)
    if completed is not None:
        query = query.where(Activity.completed == completed)
    # Pagination côté SQL : sans elle, chaque appel renvoyait toute la table (coût croissant).
    query = query.order_by(Activity.due_at.is_(None), Activity.due_at, Activity.id.desc())
    return list(session.scalars(query.offset(page * size).limit(size)))


def get_activity(session: Session, activity_id: int) -> Activity:
    activity = session.get(Activity, activity_id)
    if activity is None:
        raise NotFoundError(f"Activité {activity_id} introuvable")
    return activity


def create_activity(session: Session, data: ActivityCreate, user: CurrentUser) -> Activity:
    if data.customer_id is None and data.opportunity_id is None:
        raise ConflictError("Une activité doit être liée à un client ou à une opportunité")
    if data.type == "NOTE" and data.due_at is not None:
        raise ConflictError("Une note n'a pas d'échéance")
    activity = Activity(type=data.type, subject=data.subject.strip(), description=data.description,
                        due_at=data.due_at, customer_id=data.customer_id, opportunity_id=data.opportunity_id,
                        owner_id=data.owner_id or user.id)
    session.add(activity)
    session.flush()
    return activity


def update_activity(session: Session, activity_id: int, data: ActivityUpdate) -> Activity:
    activity = get_activity(session, activity_id)
    if activity.completed:
        raise ConflictError("Une activité terminée ne peut plus être modifiée")
    if data.subject is not None:
        activity.subject = data.subject.strip()
    if data.description is not None:
        activity.description = data.description
    if "due_at" in data.model_fields_set:
        activity.due_at = data.due_at
        activity.reminder_sent = False  # nouvelle échéance : nouveau rappel
    session.flush()
    return activity


def complete_activity(session: Session, activity_id: int) -> Activity:
    activity = get_activity(session, activity_id)
    if activity.completed:
        raise ConflictError("L'activité est déjà terminée")
    activity.completed = True
    activity.completed_at = utcnow()
    session.flush()
    return activity


def delete_activity(session: Session, activity_id: int) -> None:
    session.delete(get_activity(session, activity_id))
    session.flush()


# ---------------------------------------------------------------- réactions aux événements

def on_opportunity_won(session: Session, data: dict[str, Any]) -> Activity:
    """Opportunité gagnée : création automatique d'une tâche de lancement (kick-off) client."""
    due = utcnow() + timedelta(days=get_settings().kickoff_task_delay_days)
    activity = Activity(type="TASK", subject=f"Kick-off client : {data.get('title') or 'opportunité gagnée'}",
                        description=f"Organiser la réunion de lancement avec {data.get('customerName', 'le client')}.",
                        due_at=due, customer_id=data.get("customerId"), opportunity_id=data["opportunityId"],
                        owner_id=data["ownerId"])
    session.add(activity)
    session.flush()
    return activity


def on_customer_deleted(session: Session, data: dict[str, Any]) -> int:
    """Client supprimé / droit à l'oubli : suppression des activités liées (données personnelles)."""
    result = session.execute(delete(Activity).where(Activity.customer_id == int(data["customerId"])))
    return result.rowcount or 0


# ---------------------------------------------------------------- rappels (task.due)

def emit_due_reminders(session: Session, now: datetime | None = None) -> int:
    """Publie ``crm.activity.task-due`` pour les échéances proches.

    UPDATE ... RETURNING atomique : avec plusieurs réplicas, une tâche n'est rappelée qu'une
    fois. L'événement est écrit dans l'outbox dans la même transaction.
    """
    now = now or utcnow()
    limit = now + timedelta(minutes=get_settings().reminder_window_minutes)
    rows = session.execute(
        update(Activity)
        .where(Activity.completed.is_(False), Activity.reminder_sent.is_(False), Activity.due_at.is_not(None),
               Activity.due_at <= limit, Activity.type.in_(REMINDABLE_TYPES))
        .values(reminder_sent=True)
        .returning(Activity.id, Activity.subject, Activity.owner_id, Activity.customer_id,
                   Activity.opportunity_id, Activity.due_at)
    ).all()
    for row in rows:
        outbox.add_event(session, TOPIC_TASK_DUE, f"activity/{row.id}", {
            "activityId": row.id, "title": row.subject, "assigneeId": row.owner_id,
            "customerId": row.customer_id, "opportunityId": row.opportunity_id, "dueAt": row.due_at,
        })
    session.commit()
    if rows:
        log.info("%s rappel(s) d'échéance publiés", len(rows))
    return len(rows)
