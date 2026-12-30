# GuardianAI

GuardianAI is a privacy-first Android parental guidance and digital wellbeing
system. Parents manage transparent device rules; children control optional
data sharing, while essential safety features such as SOS remain available.

## Current status

Milestones 1–8 are implemented. Milestones 9–10 are planned; the Android app
contains Parent and Child experiences, and the web workspace is reserved for
the aggregate-only Admin portal.

Implemented capabilities include:

- Child-controlled, revocable consent and a privacy-gated Parent data view.
- Local app usage collection, opens and unlock counts, app history charts, and
  real app icons with a monogram fallback.
- App limits, blocks, schedules, instant lock, extra-time requests, and
  offline rule enforcement.
- Hybrid AI: scikit-learn `IsolationForest` analytics, Gemini Flash
  `gemini-3.5-flash-lite`, a Layer-2 PII-scrubbed notification safety check,
  a private Socratic Study Buddy, an age-aware/weekend-aware Study Planner,
  and the AI Privacy Log (Glassbox).
- OpenStreetMap maps through `osmdroid`, SAFE and RESTRICTED zones, consent-
  gated 24-hour location history, mock-GPS alerts, and SOS with PIN lockout.

AI requests require `GEMINI_API_KEY` in the backend environment. The key is
optional for local setup; the app uses its built-in fallback when Gemini is
unavailable. Never put secrets in source control or documentation.

## Requirements

- Python 3.11 or newer
- Docker Desktop with Docker Compose (for local PostgreSQL)
- JDK 17 and Android SDK (for the Android app)
- Node.js and npm (only if running the Admin web workspace)

## Quick start: backend

From the repository root, start PostgreSQL:

```powershell
docker compose up -d
```

Create the backend environment, install dependencies, configure the local
environment, and apply migrations:

```powershell
cd backend
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
Copy-Item .env.example .env
alembic upgrade head
```

Set `GEMINI_API_KEY` as an environment variable only if enabling live Gemini
requests. Start the API:

```powershell
uvicorn app.main:app --reload
```

The API is available at `http://localhost:8000`; health checks are at
`/health` and `/health/db`, with interactive documentation at `/docs`.

Run the complete backend test suite from `backend/`:

```powershell
.\.venv\Scripts\python.exe -m pytest
```

Tests use in-memory SQLite by default and do not require Docker.

## Quick start: Android

Start the backend, then build the Android app from the repository root:

```powershell
cd mobile
.\gradlew.bat testDebugUnitTest assembleDebug `
  -PguardianApiBaseUrl=http://10.0.2.2:8000/ --no-daemon
```

`10.0.2.2` reaches the host machine from the Android emulator. For a physical
device, use the development computer's reachable LAN address instead. The
debug build permits local HTTP; release builds require HTTPS.

## Quick start: Admin web workspace

The `web/` workspace is intended for aggregate-only Admin functionality.
Configure its API URL using the local `.env.example` template, then run:

```powershell
cd web
npm install
Copy-Item .env.example .env
npm run dev
```

## Evaluation & Release

The curated/synthetic 26-sample held-out evaluation reports **65.4% accuracy**,
**0.645 macro F1**, and **100% `violence_threat` recall**; it is not a
representative production benchmark. The pipeline combines on-device screening
for privacy and immediate handling with PII-scrubbed Gemini review for nuanced
gray-zone messages. Release builds enable R8/resource shrinking and require
external signing credentials for a signed APK. The live Web Admin Portal is
available at https://guardianai-admin.onrender.com.

## Privacy and database changes

Chat history stays in the child's app memory and is not stored in a backend
database. Gemini receives only privacy-bounded, PII-scrubbed inputs; payload
logs contain metadata rather than message content. Parent access to consent-
gated child data is enforced and audited.

Schema changes must use Alembic migrations. Never edit an applied migration:

```powershell
cd backend
alembic revision --autogenerate -m "describe the change"
alembic upgrade head
```
