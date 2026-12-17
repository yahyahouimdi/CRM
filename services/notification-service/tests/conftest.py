"""Faux sidecar Dapr (publications, state store avec ETag, invocation) pour les tests."""
from __future__ import annotations

import pytest
from fastapi.testclient import TestClient

from app.core.security import CurrentUser, get_current_user


class FakeDapr:
    def __init__(self) -> None:
        self.published: list[tuple[str, str, dict]] = []
        self.state: dict[str, tuple[object, int]] = {}
        self.users = {3: {"id": 3, "fullName": "Youssef Trabelsi", "email": "commercial1@crm.local"}}
        self.conflicts_to_simulate = 0

    def publish(self, pubsub, topic, data):
        self.published.append((pubsub, topic, data))

    def get_state(self, store, key):
        if key not in self.state:
            return None, None
        value, version = self.state[key]
        return value, str(version)

    def save_state(self, store, key, value, ttl_seconds=None, etag=None):
        if self.conflicts_to_simulate:
            self.conflicts_to_simulate -= 1
            raise RuntimeError("409 etag mismatch")
        current = self.state.get(key)
        if etag is not None and current is not None and str(current[1]) != etag:
            raise RuntimeError("409 etag mismatch")
        self.state[key] = (value, (current[1] + 1) if current else 1)

    def invoke_get(self, app_id, path, authorization=None):
        user_id = int(path.rsplit("/", 1)[1])
        return self.users[user_id]


@pytest.fixture
def fake_dapr():
    return FakeDapr()


@pytest.fixture
def sent_emails():
    return []


@pytest.fixture
def client(fake_dapr, sent_emails):
    from app.api import events, notifications
    from app.main import app
    from app.services.workers import InAppStore

    def components():
        c = events.Components(fake_dapr)
        c.send_email = sent_emails.append
        return c

    app.dependency_overrides[get_current_user] = lambda: CurrentUser(id=3, name="Youssef", roles=("COMMERCIAL",))
    app.dependency_overrides[events.get_components] = components
    app.dependency_overrides[notifications.get_store] = lambda: InAppStore(fake_dapr)
    yield TestClient(app)
    app.dependency_overrides.clear()
