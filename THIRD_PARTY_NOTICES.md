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

| Library | License |
|---------|---------|
| Android Gradle Plugin 8.7.3, Kotlin 2.0.21, KSP, kotlinx.serialization 1.7.3, Coroutines 1.9.0 | Apache-2.0 |
| AndroidX Core 1.15.0, Activity 1.9.3, Lifecycle 2.8.7, Compose Material 3, Room 2.6.1, WorkManager 2.10.0, Security Crypto 1.1.0-alpha06 | Apache-2.0 |
| Retrofit 2.11.0, OkHttp 4.12.0, Retrofit Kotlinx Serialization Converter 1.0.0 | Apache-2.0 |
| SQLCipher for Android (`net.zetetic:android-database-sqlcipher` 4.5.4) | BSD-3-Clause |
| scikit-learn | BSD-3-Clause |
| JUnit 4.13.2 | EPL-1.0 |
| osmdroid 6.1.20 / OpenStreetMap map tiles | Apache-2.0 / OpenStreetMap contributors |
