"""Base SQLite en mémoire et faux sidecar Dapr."""
from __future__ import annotations

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

from app.core import db
from app.core.security import CurrentUser, get_current_user
from app.models import entities  # noqa: F401 - enregistre les tables avant create_all


class FakeDapr:
    def __init__(self) -> None:
        self.state: dict[str, object] = {}

    def get_state(self, store, key):
        return (self.state[key], "1") if key in self.state else (None, None)

    def save_state(self, store, key, value, ttl_seconds=None, etag=None):
        self.state[key] = value

    def delete_state(self, store, key):
        self.state.pop(key, None)


@pytest.fixture
def session_factory(monkeypatch):
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    db.Base.metadata.create_all(engine)
    factory = sessionmaker(bind=engine, expire_on_commit=False)
    monkeypatch.setattr(db, "get_session_factory", lambda: factory)
    monkeypatch.setattr("app.api.events.get_session_factory", lambda: factory)
    return factory


@pytest.fixture
def fake_dapr():
    return FakeDapr()


@pytest.fixture
def client(session_factory, fake_dapr):
    from app.api import analytics, events
    from app.main import app

    def session_dep():
        with session_factory() as s:
            yield s

    app.dependency_overrides[get_current_user] = lambda: CurrentUser(id=2, name="Mariem", roles=("MANAGER",))
    app.dependency_overrides[events.get_dapr] = lambda: fake_dapr
    app.dependency_overrides[analytics.get_dapr] = lambda: fake_dapr
    app.dependency_overrides[db.get_session] = session_dep
    yield TestClient(app)
    app.dependency_overrides.clear()
