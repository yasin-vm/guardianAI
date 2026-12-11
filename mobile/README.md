# GuardianAI Android app

This is the Android app (`com.guardianai.app`), built with Kotlin, Jetpack
Compose Material 3, MVVM, StateFlow, and coroutines. Minimum Android version is
26.

## Build and run

Open this directory in Android Studio and run the `app` configuration. The
debug build defaults to `http://10.0.2.2:8000/`, which reaches a backend running
on the Android emulator's host. For a device on the same network, set
`guardianApiBaseUrl` to the backend host, for example:

```powershell
.\gradlew.bat assembleDebug "-PguardianApiBaseUrl=http://192.168.1.10:8000/"
```

Cleartext HTTP is enabled only for debug builds. Configure an HTTPS URL for
release builds. Backend authentication is required for pairing, consent, data
sync, and family views.

## Child privacy and permissions

Usage summaries are collected and stored on-device in an SQLCipher-encrypted
Room database. Uploads run only while the server reports `usage_summary`
consent as `GRANTED`; revocation leaves pending records on-device. Live
location is sent only after the child grants `live_location` and taps
**Share latest available location**. The app does not collect calls, SMS,
screenshots, keystrokes, or hidden monitoring data.

The Permissions screen links to Android Usage Access and battery settings and
provides OEM guidance for Xiaomi, Samsung, and Oppo. Parent screens show family
members and consent-gated usage/location data; an HTTP 403 is presented as
**Access Paused by Child Consent**.
