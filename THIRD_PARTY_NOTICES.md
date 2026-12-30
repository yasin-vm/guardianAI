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

## Direct dependencies

Versions below are those installed or declared in the manifests inspected for
this update. Python license names are from installed package metadata; web
licenses are from installed `node_modules/*/package.json`; Android licenses
are from cached Maven POM metadata or the standard SPDX license stated by the
project. A missing or ambiguous license is explicitly identified rather than
inferred.

### Backend (`backend/requirements.txt`)

| Package | Version | License |
|---------|---------|---------|
| fastapi | 0.166.0 | MIT |
| uvicorn[standard] | 0.56.0 | BSD-3-Clause |
| pydantic-settings | 2.16.4 | MIT |
| sqlmodel | 0.0.50 | MIT |
| alembic | 1.20.1 | MIT |
| psycopg[binary] | 3.3.10 | LGPL-3.0-only |
| PyJWT | 2.15.1 | MIT |
| pwdlib[argon2] | 0.4.2 | MIT (installed package classifier) |
| argon2-cffi (pwdlib extra) | 25.1.0 | MIT |
| slowapi | 0.1.10 | MIT |
| email-validator | 2.4.0 | Unlicense |
| pytest | 9.2.0 | MIT |
| httpx | 0.28.1 | BSD-3-Clause |
| firebase-admin | 7.8.0 | Apache-2.0 |
| scikit-learn | 1.10.0 | BSD-3-Clause |
| reportlab | 5.2.0 | BSD license; exact SPDX variant not stated in metadata |

### Web (`web/package.json`)

| Package | Installed version | License |
|---------|------------------|---------|
| lucide-react | 1.91.0 | ISC |
| react, react-dom | 19.3.1 | MIT |
| @tailwindcss/vite | 4.3.5 | MIT |
| @types/node | 26.6.12 | MIT |
| @types/react | 19.3.3 | MIT |
| @types/react-dom | 19.3.0 | MIT |
| @vitejs/plugin-react | 6.3.1 | MIT |
| oxlint | 1.97.0 | MIT |
| tailwindcss | 4.3.5 | MIT |
| typescript | 7.0.2 | Apache-2.0 |
| vite | 8.4.2 | MIT |

### Android (`mobile/app/build.gradle.kts` and `mobile/build.gradle.kts`)

| Direct libraries / plugins | Version | License |
|----------------------------|---------|---------|
| AndroidX Core KTX 1.15.0, Activity Compose 1.9.3, Lifecycle runtime/ViewModel 2.8.7 | As declared | Apache-2.0 (Maven POM metadata) |
| Compose UI, UI tooling/preview, Material 3, Material Icons Extended | Compose BOM 2024.12.01 | Apache-2.0 (Maven POM metadata) |
| Room runtime/ktx/compiler 2.6.1, Security Crypto 1.1.0-alpha06, WorkManager 2.10.0 | As declared | Apache-2.0 (Maven POM metadata) |
| Kotlin serialization JSON 1.7.3, Coroutines Android/test 1.9.0 | As declared | Apache-2.0 (Maven POM metadata) |
| Retrofit 2.11.0, Retrofit Kotlinx Serialization Converter 1.0.0, OkHttp 4.12.0 | As declared | Apache-2.0 (Maven POM metadata) |
| Firebase Messaging 24.1.0 | 24.1.0 | Apache-2.0 (Maven POM metadata) |
| Android Gradle Plugin 8.7.3, Kotlin plugins 2.0.21, KSP 2.0.21-1.0.28, Google Services plugin 4.4.2 | As declared | Apache-2.0 (standard project SPDX) |
| osmdroid 6.1.20 | 6.1.20 | Apache-2.0 (Maven POM metadata); map tiles also require OpenStreetMap attribution |
| JUnit 4.13.2 | 4.13.2 | EPL-1.0 (Maven POM metadata) |
| SQLCipher for Android 4.5.4 | 4.5.4 | **Unverified**: cached Maven POM contains no license entry |

The app uses Retrofit with kotlinx.serialization; Gson and Moshi are not
declared or used, so no Gson/Moshi-specific keep rules are added.
