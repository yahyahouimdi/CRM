import pytest

from app.services.dispatcher import TOPIC_EMAIL, TOPIC_INAPP, command_id
from app.services.templates import inapp_text, render
from app.services.workers import InAppStore, send_email

WON = {"id": "evt-won-1", "data": {"opportunityId": 1, "ownerId": 3, "title": "Cloud", "customerName": "Acme",
                                   "amount": 48000, "currency": "TND"}}


def test_event_becomes_email_and_inapp_commands_on_notification_component(client, fake_dapr):
    assert client.post("/events/opportunity-won", json=WON).json() == {"status": "SUCCESS"}
    topics = [(p, t) for p, t, _ in fake_dapr.published]
    assert topics == [("crm-notifications", TOPIC_EMAIL), ("crm-notifications", TOPIC_INAPP)]
    email = fake_dapr.published[0][2]
    assert email["to"] == "commercial1@crm.local" and email["template"] == "OPPORTUNITY_WON"
    assert email["notificationId"] == command_id("evt-won-1", "email")

    # Relivraison du même événement : ignorée (consommateur idempotent)
    client.post("/events/opportunity-won", json=WON)
    assert len(fake_dapr.published) == 2


def test_user_created_uses_email_from_event_and_task_due_looks_up_assignee(client, fake_dapr):
    client.post("/events/user-created", json={"id": "u1", "data": {"userId": 9, "fullName": "Nouveau",
                                                                   "email": "n@crm.local", "role": "COMMERCIAL"}})
    client.post("/events/task-due", json={"id": "t1", "data": {"activityId": 1, "assigneeId": 3, "title": "Appel",
                                                               "dueAt": "2026-12-18T10:00:00Z"}})
    emails = [d["to"] for _, t, d in fake_dapr.published if t == TOPIC_EMAIL]
    assert emails == ["n@crm.local", "commercial1@crm.local"]


def test_email_worker_is_idempotent_and_invalid_messages_are_dropped(client, sent_emails):
    command = {"notificationId": "n-1", "to": "a@crm.local", "template": "WELCOME", "variables": {}}
    for _ in range(2):
        response = client.post("/events/notifications-email", json={"id": "x", "data": command})
        assert response.json()["status"] == "SUCCESS"
    assert len(sent_emails) == 1
    assert client.post("/events/notifications-email", json={"id": "y"}).json() == {"status": "DROP"}


def test_transient_failure_asks_for_retry(client, fake_dapr):
    fake_dapr.users = {}  # auth-service ne répond pas comme prévu
    assert client.post("/events/task-due", json={"id": "t2", "data": {"assigneeId": 3}}).json() == {"status": "DROP"}

    def boom(_):
        raise ConnectionError("SMTP indisponible")

    from app.api import events
    c = events.Components(fake_dapr)
    c.send_email = boom
    result = events.handle("notif:z", {"notificationId": "z"}, c.guard, c.send_email)
    assert result == {"status": "RETRY"}


def test_inapp_flow_with_read_status(client):
    command = {"notificationId": "n-9", "userId": 3, "template": "OPPORTUNITY_WON",
               "variables": {"title": "Cloud", "amount": 10, "currency": "TND"}}
    client.post("/events/notifications-inapp", json={"id": "a", "data": command})
    items = client.get("/api/v1/notifications").json()
    assert items[0]["title"] == "Opportunité gagnée" and items[0]["read"] is False
    assert client.get("/api/v1/notifications/unread-count").json() == {"unread": 1}
    assert client.post("/api/v1/notifications/n-9/read").status_code == 204
    assert client.get("/api/v1/notifications/unread-count").json() == {"unread": 0}
    assert client.post("/api/v1/notifications/inconnue/read").status_code == 404


def test_inapp_store_retries_on_etag_conflict_and_caps_list(fake_dapr, monkeypatch):
    store = InAppStore(fake_dapr)
    fake_dapr.conflicts_to_simulate = 2
    store.add({"notificationId": "c1", "userId": 5, "template": "WELCOME"})
    assert [n["id"] for n in store.list(5)] == ["c1"]
    store.add({"notificationId": "c1", "userId": 5, "template": "WELCOME"})  # doublon
    assert len(store.list(5)) == 1


def test_templates():
    subject, body = render("OPPORTUNITY_WON", {"title": "ERP", "amount": 5, "customerName": "Acme"})
    assert "ERP" in subject and "Acme" in body
    assert render("TASK_DUE", {"title": "Appel"})[0].startswith("Échéance")
    assert inapp_text("WELCOME", {})[0] == "Bienvenue !"
    with pytest.raises(ValueError):
        render("INCONNU", {})


def test_send_email_over_smtp(monkeypatch):
    sent = []

    class FakeSMTP:
        def __init__(self, host, port, timeout):
            sent.append((host, port))

        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

        def send_message(self, message):
            sent.append(message["Subject"])

    monkeypatch.setattr("app.services.workers.smtplib.SMTP", FakeSMTP)
    send_email({"notificationId": "n", "to": "a@crm.local", "template": "WELCOME", "variables": {"fullName": "A"}})
    assert sent[1] == "Bienvenue sur le CRM"


def test_health(client):
    assert client.get("/health/live").json() == {"status": "UP"}
