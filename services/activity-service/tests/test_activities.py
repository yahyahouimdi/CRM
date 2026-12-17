from datetime import UTC, datetime, timedelta

import pytest

from app.core.problems import ConflictError, NotFoundError
from app.core.security import CurrentUser
from app.models.entities import Activity, OutboxEvent
from app.models.schemas import ActivityCreate, ActivityUpdate
from app.services import activities as service
from app.services import outbox

USER = CurrentUser(id=3, name="Youssef", roles=("COMMERCIAL",))


def test_create_requires_link_and_note_without_due_date(session):
    with pytest.raises(ConflictError):
        service.create_activity(session, ActivityCreate(type="TASK", subject="Orpheline"), USER)
    with pytest.raises(ConflictError):
        service.create_activity(session, ActivityCreate(type="NOTE", subject="N", customerId=1,
                                                        dueAt=datetime.now(UTC)), USER)
    created = service.create_activity(session, ActivityCreate(type="CALL", subject=" Appel ", customerId=1), USER)
    assert created.owner_id == 3 and created.subject == "Appel"


def test_update_complete_and_delete(session):
    a = service.create_activity(session, ActivityCreate(type="TASK", subject="T", opportunityId=4), USER)
    a.reminder_sent = True
    updated = service.update_activity(session, a.id, ActivityUpdate(dueAt=datetime.now(UTC) + timedelta(days=1)))
    assert updated.reminder_sent is False
    done = service.complete_activity(session, a.id)
    assert done.completed and done.completed_at is not None
    with pytest.raises(ConflictError):
        service.complete_activity(session, a.id)
    with pytest.raises(ConflictError):
        service.update_activity(session, a.id, ActivityUpdate(subject="x"))
    service.delete_activity(session, a.id)
    with pytest.raises(NotFoundError):
        service.get_activity(session, a.id)


def test_list_filters(session):
    service.create_activity(session, ActivityCreate(type="TASK", subject="A", customerId=1), USER)
    service.create_activity(session, ActivityCreate(type="TASK", subject="B", customerId=2, ownerId=4), USER)
    assert [a.subject for a in service.list_activities(session, owner_id=4)] == ["B"]
    assert len(service.list_activities(session, completed=False)) == 2
    assert len(service.list_activities(session, customer_id=1)) == 1


def test_reminders_are_emitted_once_through_outbox(session):
    now = datetime.now(UTC)
    session.add_all([
        Activity(type="TASK", subject="Bientôt", due_at=now + timedelta(minutes=10), customer_id=1, owner_id=3),
        Activity(type="TASK", subject="Plus tard", due_at=now + timedelta(days=3), customer_id=1, owner_id=3),
        Activity(type="NOTE", subject="Note", due_at=None, customer_id=1, owner_id=3),
    ])
    session.commit()

    assert service.emit_due_reminders(session, now) == 1
    assert service.emit_due_reminders(session, now) == 0  # pas de doublon
    events = session.query(OutboxEvent).all()
    assert [e.topic for e in events] == ["crm.activity.task-due"]


def test_opportunity_won_creates_kickoff_task_and_customer_deleted_purges(session):
    task = service.on_opportunity_won(session, {"opportunityId": 9, "ownerId": 4, "customerId": 2,
                                                "title": "ERP", "customerName": "Acme"})
    assert task.subject == "Kick-off client : ERP" and task.due_at is not None
    service.create_activity(session, ActivityCreate(type="NOTE", subject="Infos perso", customerId=2), USER)
    assert service.on_customer_deleted(session, {"customerId": 2}) == 2
    assert service.list_activities(session, customer_id=2) == []


def test_outbox_relay_publishes_cloud_event_and_retries_on_failure(session, fake_dapr):
    outbox.add_event(session, "crm.activity.task-due", "activity/1", {"activityId": 1})
    session.commit()
    fake_dapr.fail_publish = True
    assert outbox.relay_once(session, fake_dapr) == 0
    assert session.query(OutboxEvent).one().attempts == 1

    fake_dapr.fail_publish = False
    assert outbox.relay_once(session, fake_dapr) == 1
    pubsub, topic, ce = fake_dapr.published[0]
    assert (pubsub, topic) == ("crm-events", "crm.activity.task-due")
    assert ce["id"] == str(session.query(OutboxEvent).one().id)
    assert ce["type"] == "crm.activity.task-due.v1" and ce["data"] == {"activityId": 1}
