"""Migrations Alembic. Un verrou consultatif PostgreSQL empêche deux réplicas qui démarrent
en même temps d'appliquer les migrations en parallèle."""
from __future__ import annotations

from alembic import context
from sqlalchemy import create_engine, text

from app.core.config import get_settings
from app.core.db import Base
from app.models import entities  # noqa: F401 - enregistre les tables dans Base.metadata

MIGRATION_LOCK_ID = 727001


def run_migrations_online() -> None:
    url = context.config.attributes.get("url") or get_settings().database_url
    engine = create_engine(url)
    with engine.connect() as connection:
        postgres = connection.dialect.name == "postgresql"
        if postgres:
            connection.execute(text("SELECT pg_advisory_lock(:id)"), {"id": MIGRATION_LOCK_ID})
            connection.commit()
        try:
            context.configure(connection=connection, target_metadata=Base.metadata)
            with context.begin_transaction():
                context.run_migrations()
        finally:
            if postgres:
                connection.execute(text("SELECT pg_advisory_unlock(:id)"), {"id": MIGRATION_LOCK_ID})
                connection.commit()


run_migrations_online()
