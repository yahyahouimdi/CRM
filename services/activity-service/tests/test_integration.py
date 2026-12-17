"""Intégration : vraie base PostgreSQL (Testcontainers) + migrations Alembic + seed."""
import pytest

pytest.importorskip("testcontainers.postgres")


@pytest.mark.integration
def test_alembic_migrations_and_seed_on_postgres():
    from alembic import command
    from alembic.config import Config
    from sqlalchemy import create_engine, text
    from sqlalchemy.orm import sessionmaker
    from testcontainers.postgres import PostgresContainer

    from app.services.activities import emit_due_reminders

    with PostgresContainer("postgres:18.7-alpine", driver="psycopg") as pg:
        url = pg.get_connection_url()
        cfg = Config("alembic.ini")
        cfg.attributes["url"] = url
        command.upgrade(cfg, "head")

        engine = create_engine(url)
        with engine.connect() as conn:
            assert conn.execute(text("SELECT count(*) FROM activities")).scalar() == 5
        with sessionmaker(bind=engine)() as session:
            # La tâche seedée à échéance dans 30 minutes déclenche un rappel (UPDATE ... RETURNING)
            assert emit_due_reminders(session) == 1
            assert session.execute(text("SELECT count(*) FROM outbox")).scalar() == 1
