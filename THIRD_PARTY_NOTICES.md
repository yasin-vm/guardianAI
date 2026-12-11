# Third-Party Notices

Keep this file up to date. Add a row whenever you copy or adapt code from
another project, and always keep that project's license notice.

## Source code copied or adapted

No code copied from other projects. The application code, models, tests and
docs were written from scratch.

Adapted from tool defaults (Alembic, MIT license): `backend/alembic.ini`,
`backend/alembic/env.py` and `backend/alembic/script.py.mako` follow the
standard files that `alembic init` generates, with GuardianAI-specific changes.

## Reference-only projects (ideas, no code copied)

| Project | License | Used for |
|---------|---------|----------|
| fastapi/full-stack-fastapi-template | MIT | Backend structure conventions |
| Acutis Firewall | MIT | Web filter design (Milestone 6) |

Rules:

* MIT / Apache-2.0 / BSD: allowed with attribution.
* GPL / AGPL: do NOT copy into this project.
* No LICENSE file in the repository: do NOT copy.

## Libraries (installed via package managers, each under its own license)

FastAPI, Uvicorn, SQLModel, SQLAlchemy, Alembic, Pydantic, pydantic-settings,
psycopg, PyJWT, pwdlib, argon2-cffi, slowapi, email-validator, pytest, httpx.
Check each project's page for its current license.
