import os

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.pool import StaticPool
from sqlalchemy.engine import make_url
from sqlmodel import Session, SQLModel, create_engine

from app.core.config import settings
from app.core.rate_limit import limiter, pairing_lockout
from app.db import models  # noqa: F401  (registers tables)
from app.db.session import get_session
from app.main import app


def _validate_test_database_url(test_db_url: str) -> None:
    database_name = make_url(test_db_url).database
    if database_name is None or not database_name.endswith("_test"):
        raise RuntimeError(
            "TEST_DATABASE_URL must target a database whose name ends with "
            "'_test'; refusing to run tests against a non-test database."
        )


@pytest.fixture(autouse=True)
def _reset_test_env(monkeypatch):
    monkeypatch.setattr(settings, "environment", "test")
    monkeypatch.setattr(
        settings, "secret_key", "test-only-signing-key-at-least-32-bytes-long"
    )
    limiter.reset()
    pairing_lockout.reset()
    yield
    limiter.reset()
    pairing_lockout.reset()


@pytest.fixture()
def engine():
    """Fresh in-memory SQLite DB per test by default, or TEST_DATABASE_URL if set."""
    test_db_url = os.getenv("TEST_DATABASE_URL")
    if test_db_url:
        _validate_test_database_url(test_db_url)
        engine = create_engine(test_db_url)
        SQLModel.metadata.drop_all(engine)
        SQLModel.metadata.create_all(engine)
        yield engine
        SQLModel.metadata.drop_all(engine)
        engine.dispose()
        return

    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    SQLModel.metadata.create_all(engine)
    yield engine
    engine.dispose()


@pytest.fixture()
def session(engine):
    with Session(engine) as session:
        yield session


@pytest.fixture()
def client(engine):
    def _override():
        with Session(engine) as session:
            yield session

    app.dependency_overrides[get_session] = _override
    with TestClient(app) as test_client:
        yield test_client
    app.dependency_overrides.clear()
