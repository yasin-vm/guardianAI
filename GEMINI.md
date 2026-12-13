# GuardianAI - Agent Context

You are helping build GuardianAI, a privacy-preserving parental guidance and
digital wellbeing system. Read `docs/PLAN.md` for the full plan and
`.agents/rules/core-rules.md` for non-negotiable rules.

## Architecture

* `backend/`   FastAPI + SQLModel + Alembic + PostgreSQL 16 (Python 3.11+)
* `mobile/`    Single Android app (Kotlin, Compose), Parent Mode + Child Mode
* `web/` React + TypeScript + Vite + Tailwind role-based portal (Parent now,
  aggregate-only Admin in Milestone 10)

## Core model (Family Agreement)

* Rules (limits, blocks, schedules, web filter): Parent sets, always enforced.
* Data sharing (usage detail, location, flagged content): Child consents,
  revocable at any time. Default is REVOKED.
* Safety Net (SOS, tamper alerts): cannot be silently disabled.

## Working style

* Work one milestone at a time, in the order of `docs/PLAN.md`.
* Write or update tests with every change; run `pytest` before finishing.
* Schema changes go through Alembic migrations only.
* Never print or commit secrets; use environment variables.
