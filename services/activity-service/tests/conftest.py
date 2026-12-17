"""Fixtures : base SQLite en mémoire et faux sidecar Dapr (tests unitaires sans Docker)."""
from __future__ import annotations

import os

os.environ.setdefault("BACKGROUND_JOBS_ENABLED", "false")

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402
from sqlalchemy import create_engine  # noqa: E402
from sqlalchemy.orm import sessionmaker  # noqa: E402
from sqlalchemy.pool import StaticPool  # noqa: E402

from app.core import db  # noqa: E402
from app.core.security import CurrentUser, get_current_user  # noqa: E402


class FakeDapr:
    """Remplace le sidecar : mémorise les publications et le state store."""

    def __init__(self) -> None:
        self.published: list[tuple[str, str, dict]] = []
        self.state: dict[str, object] = {}
        self.fail_publish = False

    def publish_cloud_event(self, pubsub, topic, cloud_event, partition_key=None):
        if self.fail_publish:
            raise ConnectionError("sidecar indisponible")
        self.published.append((pubsub, topic, cloud_event))

    def get_state(self, store, key):
        return (self.state.get(key), "1") if key in self.state else (None, None)

    def save_state(self, store, key, value, ttl_seconds=None, etag=None):
        self.state[key] = value


@pytest.fixture
def session_factory(monkeypatch):
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    db.Base.metadata.create_all(engine)
    factory = sessionmaker(bind=engine, expire_on_commit=False)
    monkeypatch.setattr(db, "get_session_factory", lambda: factory)
    monkeypatch.setattr("app.api.events.get_session_factory", lambda: factory)
    return factory


@pytest.fixture
def session(session_factory):
    with session_factory() as s:
        yield s


@pytest.fixture
def fake_dapr():
    return FakeDapr()


@pytest.fixture
def client(session_factory, fake_dapr):
    from app.api import events
    from app.core.idempotency import IdempotencyGuard
    from app.main import app

    app.dependency_overrides[get_current_user] = lambda: CurrentUser(id=3, name="Youssef", roles=("COMMERCIAL",))
    app.dependency_overrides[events.get_guard] = lambda: IdempotencyGuard(fake_dapr, "statestore-redis")
    yield TestClient(app)
    app.dependency_overrides.clear()
