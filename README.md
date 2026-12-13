# GuardianAI

Privacy-preserving parental guidance and digital wellbeing system.
Child-Controlled Consent + Privacy-Bounded AI. Full plan: `docs/PLAN.md`.

## Status

| Milestone | Status |
|-----------|--------|
| 1. Infrastructure & database foundation | Done |
| 2. Auth, pairing, ConsentGatekeeper (hardened) | Done |
| 3. Android core & local telemetry | Done |
| 4. App blocking & permission watchdog | Implemented; phone test pending |
| 5. Schedules & request flow | Next |

## Requirements

* Python 3.11+
* Docker Desktop (for PostgreSQL 16)
* Android Studio (from Milestone 3 onward)

## Run the backend (Milestone 1)

```bash
# 1. Start PostgreSQL
docker compose up -d

# 2. Create a virtual environment and install dependencies
cd backend
python -m venv .venv
source .venv/bin/activate          # Windows: .venv\Scripts\activate
pip install -r requirements.txt

# 3. Configure environment
cp .env.example .env               # Windows: copy .env.example .env

# 4. Create the 15 tables
alembic upgrade head

# 5. Start the API
uvicorn app.main:app --reload
```

Then open:

* http://localhost:8000/health      -> `{"status":"ok"}`
* http://localhost:8000/health/db   -> database check
* http://localhost:8000/docs        -> OpenAPI docs

## Run the tests

```bash
cd backend
pytest
```

Tests use in-memory SQLite, so Docker is not required. They also verify that
the Alembic migration applies, matches the models exactly (no drift), and
downgrades cleanly.

## Changing the database later

Never edit an applied migration. Change `app/db/models.py`, then:

```bash
alembic revision --autogenerate -m "describe the change"
alembic upgrade head
```

The `test_migration_matches_models_no_drift` test fails if you forget the
migration.
