# Core Rules (non-negotiable)

## Privacy and consent

1. Every Parent endpoint that returns child data (usage, flagged content, live
   location, location history) MUST depend on the ConsentGatekeeper. If consent
   is not GRANTED it returns HTTP 403. No exceptions, no bypass flags.
2. Consent defaults to REVOKED. Every consent change writes a row to
   `consent_history`.
3. Every Parent access to child data (allowed or denied) writes to `audit_log`.
4. Rules enforcement on the child device must not depend on sharing consent.
5. SOS must work even when location sharing is off (Safety Net).

## AI

6. Gemini receives only anonymized, bucketed aggregates: no user_id, device_id,
   names, emails, snippets, or raw timestamps.
7. Every outgoing Gemini payload is logged so it can be audited.
8. If `ai_service_enabled` is false, AI endpoints return a clear "AI disabled"
   response and make no external call.

## Out of scope (do not build)

Call/SMS reading, screenshots, keylogging, hidden/stealth monitoring.

## Code quality

* Type hints everywhere in Python; Pydantic models for all request/response bodies.
* Tests required for every endpoint, including the denial paths.
* No secrets in code, logs, or the repository.
* Do not copy GPL code or code without a license (see THIRD_PARTY_NOTICES.md).

## Non-Regression Guardrails

* Never refactor unrelated files when adding a new feature.
* Prefer new isolated helper, classifier, or UI files plus minimal 1-line hooks.
* Run existing backend `pytest` and Android `testDebugUnitTest` before declaring done.
