# GuardianAI: Privacy-First Parental Guidance & Digital Wellbeing System

## 1. Project Goal

Build GuardianAI, a parental control and digital wellbeing system that is
effective but not invasive. It combines a Family Agreement Model with
Privacy-Bounded AI.

### 1.1 Family Agreement Model

| Group        | Who controls it                   | Examples                                      |
|--------------|-----------------------------------|-----------------------------------------------|
| Rules        | Parent sets; child sees them      | Time limits, app blocks, bedtime, web filter  |
| Data Sharing | Child consents; revocable anytime | Usage details, location, flagged content      |
| Safety Net   | Neither side can disable silently | SOS, tamper alerts, "protection disabled"     |

### 1.2 Core Principles

* The Child app collects usage telemetry locally at all times, so the child's
  own dashboard and enforcement work even when Parent sharing is OFF.
* Rules (limits, blocks, schedules, web filter) stay enforced regardless of
  data-sharing consent.
* A zero-bypass ConsentGatekeeper in the backend guards every Parent data
  endpoint. Consent not GRANTED => HTTP 403.
* Gemini receives ONLY anonymized, bucketed aggregates. Never PII, names,
  raw timestamps, or raw logs. Every outgoing AI payload is logged.
* Every Parent access to child data (allowed or denied) is audit-logged and
  visible to the child.
* The child can export or delete their own data.
* Out of scope by design: call/SMS reading, screenshots, keylogging, iOS.

## 2. Technology Stack

Mobile (single Android app, Parent Mode + Child Mode)
* Kotlin, Jetpack Compose (Material 3), MVVM + StateFlow + Coroutines
* Room (encrypted with SQLCipher), Retrofit + OkHttp + Kotlinx Serialization
* WorkManager + ForegroundService
* UsageStatsManager, AccessibilityService, FusedLocationProviderClient,
  DevicePolicyManager (Device Admin), VpnService (local DNS filter),
  NotificationListenerService (optional, consented)
* Android Studio + Gradle (Kotlin DSL)
* Maps: OpenStreetMap via `osmdroid` (Apache-2.0); no paid map SDK or billing
  card is required.

Backend
* Python 3.11+, FastAPI, Uvicorn, Pydantic v2
* SQLModel (built on SQLAlchemy) + Alembic
* PyJWT (access + refresh tokens), pwdlib[argon2] for password hashing
  (Passlib is unmaintained), rate limiting
* Transparent statistical analytics with `pandas`; `google-genai` SDK
  (Gemini Flash, key via GEMINI_API_KEY)
* reportlab (PDF) + csv, pytest + httpx

Infrastructure
* Local PostgreSQL 16/18; SQLite for fast tests.
* Firebase Cloud Messaging Spark free plan, sent from FastAPI via
  `firebase-admin` (no Cloud Functions); TLS in production, secrets via env only.

Admin Web
* Parent Mode lives exclusively in the GuardianAI Android app.
* `web/` is reserved for the Milestone 10 Admin Portal and will show only
  system-wide aggregate data, system logs, and the AI service setting.

## 3. Reuse Policy (free code)

* Backend conventions: fastapi/full-stack-fastapi-template (MIT).
* Web filter reference: Acutis Firewall (MIT).
* Official Google libraries/samples (Apache 2.0): Room, WorkManager, Compose.
* GPL code (e.g. Nudge): learn from it, do NOT copy.
* Repos with no visible LICENSE file: do NOT copy. Ideas only.
* Keep THIRD_PARTY_NOTICES.md updated.

## 4. Monorepo Structure

    guardian-ai/
    ├── GEMINI.md
    ├── THIRD_PARTY_NOTICES.md
    ├── .agents/rules/core-rules.md
    ├── docker-compose.yml
    ├── docs/PLAN.md
    ├── backend/
    │   ├── app/
    │   │   ├── main.py
    │   │   ├── core/       (config, security, rate limiting)
    │   │   ├── db/         (models, session)
    │   │   ├── routers/    (auth, family, consent, usage, policies, schedules,
    │   │   │                requests, location, ai, reports, admin)
    │   │   └── services/   (consent_gatekeeper, anonymizer, habit_engine,
    │   │                    content_classifier, gemini_service, geofence,
    │   │                    fcm_service, audit_service, report_service)
    │   ├── alembic/
    │   ├── tests/
    │   ├── requirements.txt
    │   └── .env.example
    ├── mobile/
    └── web/

## 5. Database Schema

### 5.1 Created in Milestone 1 (tables 1-15)

1.  families: id, family_name, pairing_code, pairing_expires_at, created_at
2.  users: id, family_id, role (PARENT|CHILD|ADMIN), name, email, password_hash,
    emergency_pin_hash, pin_failed_attempts, pin_locked_until, created_at
3.  devices: id, child_user_id, device_name, os_type, fcm_token, latest_lat,
    latest_lng, battery_level, last_seen_at
4.  consent_permissions: id, child_user_id, permission_type (usage_summary |
    flagged_searches | live_location | location_history | notifications),
    status (GRANTED|REVOKED), updated_at
5.  consent_history: id, child_user_id, permission_type, old_status, new_status,
    changed_at
6.  usage_logs: id, device_id, app_name, package_name, category, duration_mins,
    recorded_at
7.  app_restriction_policies: id, family_id, child_user_id, app_name,
    package_name, time_limit_mins, is_blocked, updated_at
8.  flagged_content_logs: id, device_id, source_type (search|notification|
    purchase_alert), snippet, risk_label, detected_at
9.  ai_insights: id, child_user_id, risk_score (0-100), predicted_next_day_mins,
    summary_text, recommendation, generated_at
10. safe_zones: id, family_id, zone_name, latitude, longitude, radius_meters,
    zone_type (SAFE | RESTRICTED, added in Milestone 8), created_at
11. emergency_sos: id, child_user_id, device_id, latitude, longitude, status,
    triggered_at
12. alerts: id, family_id, child_user_id, alert_type, severity, message,
    is_read, created_at
13. system_logs_and_config: id, ai_service_enabled, event_type, details,
    created_at
14. refresh_tokens: id, user_id, token_hash, expires_at, revoked_at
15. audit_log: id, family_id, actor_user_id, child_user_id, action, resource,
    result (ALLOWED|DENIED), created_at

### 5.2 Added later via Alembic (tables 16-22)

16. schedules: id, child_user_id, schedule_type (BEDTIME|SCHOOL|CUSTOM),
    days_of_week, start_time, end_time, allowed_packages, is_active
17. requests: id, child_user_id, request_type (MORE_TIME|UNBLOCK_APP|
    INSTALL_APP), package_name, minutes_requested, status (PENDING|APPROVED|
    DENIED), decided_by, created_at, decided_at
18. web_filter_policies: id, child_user_id, blocked_categories,
    safesearch_enforced, custom_blocklist, custom_allowlist, updated_at
19. location_history: id, device_id, latitude, longitude, recorded_at
    (consent-gated, auto-deleted after 24h)
20. focus_sessions: id, child_user_id, duration_mins, blocked_packages,
    started_at, ended_at, completed
21. rewards: id, child_user_id, reason, bonus_mins, granted_by, created_at
22. family_agreement_rules: id, family_id, rule_text, linked_policy_type,
    linked_policy_id, agreed_by_child, created_at

## 6. Implementation Plan

Milestone execution order for the February deadline:
**M4 -> M5 -> M7 -> M8 -> M9 -> M10 -> M6 LAST**

### Phase 1: MVP Core

Milestone 1: Infrastructure & Database Foundation   [DONE]
* docker-compose.yml (PostgreSQL 16).
* FastAPI skeleton, Alembic migration for tables 1-15, CORS, /health,
  OpenAPI docs at /docs.
* .env.example, requirements.txt, pytest setup.

Milestone 2: Auth, Pairing & Zero-Bypass Consent Gatekeeper   [DONE]
* JWT register/login (access + refresh) for PARENT, CHILD, ADMIN; login rate limit.
* Multiple parents and children per family.
* Parent generates a 6-digit pairing code (expires in 10 min); Child redeems
  it and registers a device.
* Child toggles consent; every toggle writes consent_history.
* ConsentGatekeeper dependency on ALL parent read endpoints (usage, flagged
  content, live location, location history): not GRANTED => 403.
* Audit log entry for every Parent access; Child can read it.
* Full pytest suite: revoked, expired code, wrong family, wrong role.

Milestone 3: Android Core & Continuous Local Telemetry   [DONE]
* Login, Role Selection, Pairing UI.
* Child Mode: UsageStatsManager collector, WorkManager sync, ForegroundService,
  encrypted Room storage (collects even when consent is REVOKED), sync only
  consented data, My Usage screen, Privacy Consent screen, "Who viewed my
  data" screen, onboarding for Usage Access + battery optimization
  (with OEM guidance for Xiaomi/Samsung/Oppo).
* Android Parent Mode: Wellbeing Dashboard; "Access Paused by Child Consent" on 403.

Milestone 4: App Blocking & Permission Watchdog   [IMPLEMENTED; PHONE TEST PENDING]
* Policy CRUD + consent-independent Child policy sync endpoint.
* Parent UI for daily limits and blocks; Child sees active rules transparently.
* Encrypted Room policy cache; AccessibilityService and UsageStatsManager
  fallback evaluate cached rules offline and show a full-screen restriction.
* Watchdog reports disabled Usage Access / Accessibility and clock or time
  zone changes, warns the Child, and sends a non-invasive Parent alert.
* Child device syncs its launchable installed app catalog (app name, package
  name, and category only; never usage duration) so Android Parent Rules can
  show a searchable, filterable list of installed apps with one-tap block or
  daily time-limit editing.

### Phase 2: Smart Exceptions

Milestone 5: Schedules & Request Flow
* Recurring Bedtime and School-hours schedules with day/time windows,
  parent-managed allowed packages, and essential Phone/Dialer/Emergency apps
  always available. Schedule enforcement is local and continues offline.
* Instant Parent Pause/Lock applies immediately, syncs to the Child device,
  and is enforced offline without disabling emergency access.
* Child requests cover more time, unblock, and install flows. "Ask for More
  Time" supports +15 or +30 minutes with an optional short reason; Parents can
  approve or deny. Approval creates a package-scoped Smart Exception that
  expires at its granted deadline and automatically re-locks without a
  follow-up network request.
* FCM HTTP v1 delivers policy, schedule, lock, request, and approval updates
  in both directions. Missing Firebase credentials disable push delivery
  gracefully; local policy sync and enforcement continue to work.
* Age-Group Child Tiers: `KIDS_6_10`, `PRETEEN_11_14`, and `TEEN_15_17`.
  Each tier provides age-appropriate restriction presets and a matching Child
  UI mode: simplified rules/setup status for younger children, and the full
  privacy, access-log, and usage controls for older tiers. Parents choose the
  tier. Presets progress from shorter entertainment windows and simpler
  bedtime routines for younger children, through balanced study/play schedules
  for preteens, to negotiated limits and greater self-management for teens;
  changing a tier never weakens the Family Agreement or emergency access.
* Consent-gated Live Active App Status shares `active_package`,
  `active_app_name`, and `active_since` only while `usage_summary` consent is
  GRANTED. Revoking consent clears the shared status; local rules enforcement
  remains independent of sharing consent.

### Phase 3: Intelligence

Milestone 7: AI Analytics, Content Classifier & Gemini Assistant
* seed_demo_data.py: 30 days of realistic usage data.
* Anonymizer: strips IDs, names, emails; buckets values; no raw timestamps;
  logs every Gemini payload.
* Habit Engine: late-night ratio, gaming spikes, category breakdown,
  app-hopping (rapid app-switching bursts), digital-fatigue indicators,
  risk_score (0-100), next-day prediction, gentle anomaly detection.
* Digital Biomarkers compare the child's late-night ratio, circadian drift,
  app-hopping, and digital-fatigue index against the child's own rolling
  14-day baseline, with an explainable risk breakdown.
* Consent fallback: when `flagged_searches` or `notifications` consent is
  REVOKED, sensitive content is never analyzed or stored; AI warnings and
  recommendations use only anonymized aggregate habit metrics.
* Content classifier for risky searches/purchase alerts (only with consent).
* Cyberbullying and chat boundary: incoming notification previews may be
  processed only when the dedicated `notification_content` consent (added as
  its own permission, default REVOKED) is GRANTED. Never read or access raw
  chat databases, SMS, or call logs.
* AI Glassbox screen: "See exact anonymized JSON sent to AI", demonstrating
  that zero PII leaves the device/system boundary.
* Actionable Parent AI Assistant suggests one-tap rule or schedule changes;
  every change ALWAYS requires explicit Parent confirmation.
* Private Child AI Coach and Study Planner explain the child's own habits and
  generate personalized study/focus plans; their content is strictly
  unreadable by parents.
* Respect ai_service_enabled (clear "AI disabled" response).

### Phase 4: Safety, Wellbeing & Admin

Milestone 8: Safety Features
* Core deliverables first: automatic GPS updates; consent-gated Live Location
  and Safe Zones using OpenStreetMap `osmdroid`, backend Haversine geofencing,
  and FCM enter/exit alerts; "I arrived safely", low-battery alerts, and
  consent-gated 24h location history.
* Safety Net Emergency SOS with PIN verification and 5-attempt lockout; SOS
  works even when location sharing is OFF.
* Phase 2 extras, only after core deliverables pass: Restricted / Off-Limits
  Zones (`zone_type: RESTRICTED`) and Mock-GPS / fake-location detection.
* Implemented: one-tap external `Directions` from the Parent Map uses the
  child's latest valid coordinates, preferring Google Maps and falling back to
  another installed map app.

Milestone 9: Wellbeing & Family Features
* Focus Mode, Reward system, Family Digital Contract, weekly goals,
  child data export/delete.
* Trust Score / Graduated Autonomy: healthy focus and sleep streaks unlock
  agreed perks cleanly.

Milestone 10: Reports, Admin Portal & E2E Verification
* Weekly Wellbeing Report (PDF + CSV), consent-aware.
* `web/` is reserved for the Admin Portal; Parent Mode lives exclusively in
  the Android app. The Web shell supports ADMIN login and ONLY system-wide
  aggregate totals (total users by role, AI calls today), system logs, and the
  `ai_service_enabled` toggle.
  Admins NEVER see per-child rows, even anonymized, or child usage content.
* End-to-end tests: consent revoke/grant, offline blocking, bedtime,
  geofence, SOS, anonymizer leak test, security checklist.

### Final Phase: OS-Sensitive Hardening (execute last)

Milestone 6: Uninstall Protection & On-Device Web Filter
* Device Admin: uninstall requires Parent PIN; deactivation alerts Parent.
* On-device `VpnService` local DNS filter (adult, gambling, malware),
  SafeSearch, and custom lists. Browsing history is never uploaded.
* Guided Setup Lock & Permission Tamper Alerts: optional parent-enabled mode
  that redirects non-essential apps to a one-tap Settings prompt when required
  OS permissions (Usage Access, Notification Access, Location, Notifications)
  are missing (Phone, Emergency, SOS, and Settings always stay open; never
  forces data-sharing consent ON), plus remote parent tamper alerts.
* Optional Consented On-Device In-Chat Safety Check (future enhancement):
  local-only keyword screening inside open messaging apps strictly when
  `notification_content` consent is ON; zero raw chat text leaves the device.

### Milestone 11: Android Enhancements

#### 11.1 Physical Wellbeing Guards — Done

* Charging and overheat alerts at or above 39°C.
* Walking detection using `TYPE_STEP_DETECTOR`.
* Screen-on dark-room detection using `TYPE_LIGHT`.
* 20-20-20 eye-rest and water reminders. Doomscroll breathing reminders were
   removed.

#### 11.2 Demo Server URL Setting — Skipped

* No in-app Demo Server URL setting is planned for this milestone.

#### 11.3 Custom Polygon Geofence Zones — Done

* Optional `Circle | Draw Shape` mode
   in `ZoneLocationPickerDialog` (`osmdroid` tap-to-draw polygon with
   Undo/Clear) backed by optional `polygon_points` + Ray-Casting
   point-in-polygon detection alongside existing Haversine circles.

### Milestone 12: Final-Year Excellence Upgrades

#### 12A. Three-Tier Gray-Zone Safety Routing

* Aggregate the on-device classifier's non-safe class probabilities into a
   harm-risk score: below `0.35` stays local; `0.35` to below `0.55`, or
   subtle sarcasm/exclusion cues, submits scrubbed text for Gemini context
   review; `0.55` and above takes the immediate high-risk alert path.
* Gemini distinguishes friendly teasing from targeted bullying, exclusion,
   passive-aggressive harassment, coercion, and grooming without assuming a
   repeated pattern from one message.
* Keep `notification_content` consent mandatory, scrub PII before any request,
   avoid requests for ordinary safe messages, and dedupe screening for 60
   seconds.

#### 12B. Physical Wellbeing Companion

* Add an animated side-peek Sanctuary Shield companion poster for Physical
   Wellbeing reminders while keeping notifications enabled.
* Rename the reminder action from `Test nudge` to `Preview reminder`.

#### 12C. Storage and Reliability Hardening

* Use data-only high-priority FCM messages.
* Enable R8-minified Release APKs with `isMinifyEnabled` and
   `isShrinkResources`.
* Add Neon database retention pruning: LocationHistory and read Alerts are
  retained for 30 days; AuditLogs for 90 days; unread/active SOS is untouched.

#### 12D. Final Evaluation and Submission Readiness

* Report ML Accuracy, Precision, Recall, F1, and a Confusion Matrix.
* Evaluation metrics and `THIRD_PARTY_NOTICES.md` are complete; final secret
  and strong-password rotation remains pending and is deliberately scheduled
  last.

### Production Hardening Roadmap

#### Batch 1 — Proper Core Fixes — Done

1. Replace the `source_app` tier suffix hack with an optional
   `ml_tier: str | None = None` field in `NotificationScreenWrite`, the
   Android Retrofit DTO, and the screening service.
2. Convert alert pushes to data-only high-priority FCM so
   `GuardianMessagingService.onMessageReceived` always owns Sanctuary Shield
   icon/color rendering, notification dedupe, and live `AlertRefreshSignal`
   updates in both foreground and background.
3. Add automated Neon database retention pruning:
   - raw location pings and read alerts: 30 days;
   - audit logs: 90 days; unread/active SOS alerts are never pruned.
4. Replace the one-shot Accessibility-OFF Watchdog alert with a pinned,
   ongoing `"Protection paused · Tap to restore"` banner. Add calm escalating
   reminders at 2 minutes, 5 minutes, and 15 minutes, plus a second escalated
   Parent alert after 5 minutes while preserving Phone, Emergency, SOS, and
   Settings availability.

#### Batch 2 — Features and UX Polish — Done

* Multimodal `AI Study Buddy`: Android `RecognizerIntent` voice input and
  optional `TextToSpeech` read-aloud, plus `PickVisualMedia` photo capture,
  maximum 1024px JPEG conversion, and
  `POST /ai/study-buddy/image` Gemini Vision hints. No permanent image storage.
* Companion and clarity polish: side-peek animated Guardian companion poster
  for water, eye-rest, walking, and dark-room reminders; rename
  `Test nudge` to `Preview reminder`; clean visual `Study Plan` cards; show
  Parent Home `Battery % · In <Zone>`; and relabel `Focus` as `Study Balance`.

#### Notification Noise, Red High-Risk Styling, and Mark-All-Read — Done

* Contextualize broad Layer-2 safety cues so ordinary college notices do not
  escalate; LOW findings remain stored for review without generic alerts or
  pushes, while MEDIUM/HIGH findings still alert and push.
* Add severity-aware red styling for high-risk alerts and pushes, keep LOW
  findings in a collapsed gray-zone section outside the unread badge, and add
  one-tap marking for routine alerts and flagged notifications while skipping
  SOS alerts.

#### Batch 3 — Release, Metrics, and Security — Done

* Configure R8 minification and resource shrinking for Release APKs. Signing
  reads only external `keystore.properties` or environment variables; the
  verified local release build was unsigned because no signing credentials
  were configured.
* Save Accuracy, per-class and macro Precision/Recall/F1, and the Confusion
  Matrix in `backend/scripts/harm_text_model_metrics.json`. The report clearly
  identifies its curated/synthetic dataset.
* Update `THIRD_PARTY_NOTICES.md`; any dependency license not verified from
  package metadata is marked as unverified.

### Conversational Ask AI Multi-Rule Proposals — Implemented; device test pending

* Inline `Ask AI` proposals use the child's tracked apps, current policies, and
  consent-available usage summary. The Parent can review checked-by-default
  app blocks, allow rules, daily limits, and schedules, then explicitly choose
  `Approve & Apply` or `Dismiss`. The ask endpoint never changes policies;
  Android calls existing Parent APIs only after approval. Child-only Focus
  Mode is not changed. Device validation remains pending.

### Future Work (Post-Submission)

* Gemini Live API: real-time, streaming two-way voice AI, accessed through a
  backend proxy.
* Bidirectional Parent ↔ Child Live Location & Shortest Road Path: show the
  Parent's pin in the Child app when the child is alone, plus in-app OSRM /
  road-snapped routing behind an explicit consent toggle.

### Planned / Polish

* Green Safe Zone `Stay-in Alert` toggle with a Child-side warning and a red
  `HIGH` Parent push when leaving a Stay-in Safe Zone or entering a Red
  Restricted Zone; notify both Child and Parent.
* Attractive rule-creation and edit dialogs: Sanctuary Shield rounded modals
  with icons, clear helper text, and an emerald `#0F766E` call-to-action.
* Child `Map` live own-location and own safe zones: use a read-only
  child-scoped zone endpoint for saved zones or local GPS for the Child's own
  position. Render only real Child-owned data; never show a Parent pin. Parent
  live location remains Post-Submission Future Work.

### Pending / Optional

* Produce a signed Release APK using external signing credentials.
* Run live device smoke tests, including SOS while at home.
* Record and back up a 2-minute demo video with diagrams and screenshots.
* LAST, rotate all 4 exposed secrets (Neon database password, Render
  `SECRET_KEY`, `GEMINI_API_KEY`, Firebase Admin key) and update strong
  passwords.

### Live Device Test Matrix

| Test | Status |
|---|---|
| Dark-room reminder | Tested |
| `Preview reminder` | Tested |
| Charging / ≥39°C overheat | Untested |
| Walking while scrolling | Untested |
| Eye-rest reminder | Untested |
| Water break reminder | Untested |
| SOS at home | Untested |
| PaymentGuard return-to-app | Untested |
| Study Buddy Gallery / Camera / Mic / TTS Stop | Untested |
| Watchdog notification tap | Untested |
| `Mark all read` | Untested |
| Focus / Bedtime | Untested |
| Web Filter / DNS | Untested |
| Search Safety | Untested |
| Geofence entry / exit | Untested |
| Ask AI rule proposal approval | Untested |

### Check / Optional

* Today's location path/route trail on map: inspect whether consented history
  is available for today and render an understandable trail when requested.

#### Optional Milestone 13 Candidates — Not Implemented

* Parent ON/OFF toggle for Child `AI Study Buddy`.
* Manglish + English Cyberbullying ML benchmark.
* Explainable Personal Behavioral Anomaly Detection.
* On-Device Image/Meme OCR Safety.
* SHA-256 hash-chained audit logs.

Other unprioritized ideas retained for later consideration:
* Voice-note local STT safety.
* Acoustic SOS distress trigger.

#### Known Platform and Free-Tier Limits

* Render Free sleeps for about 15 minutes, producing roughly 30–50 second
  cold wake-ups.
* One Gemini API key is used with deterministic fallback mode.
* Android Accessibility/App Info APIs cannot provide production-grade MDM
  Device Owner enforcement; production requires Enterprise Device Owner.
* GPay/UPI sideloaded builds can receive Accessibility warnings; production
  requires the Play Store declaration and UPI Circle process.
* Process-memory `slowapi` counters and in-process dedupe state reset on
  application restart.

## 7. Definition of Done (every milestone)

* All pytest tests pass; endpoints appear in /docs.
* Alembic migration applies cleanly on an empty database.
* Zero-bypass consent tests still pass.
* No PII in any Gemini request (automated test).
* Android features tested on a real device.
* THIRD_PARTY_NOTICES.md updated.

## 8. Known Risks

* AccessibilityService, VpnService, Device Admin and Usage Access are
  tightly controlled by Google Play policy. Sideloaded APK/demo is fine;
  public release needs a written policy justification.
* Google Play expects narrower APIs than AccessibilityService where possible.
  Design Milestone 4 so blocking can fall back to UsageStatsManager +
  overlay permission, and keep AccessibilityService as the stronger mode for
  sideloaded/demo builds.
* OEM battery optimizers can kill background services.
* A child can disable OS permissions; the Watchdog and tamper alerts handle
  this transparently.
* Reused code must match its license (see section 3).
