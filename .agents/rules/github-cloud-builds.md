# Android Build Rule — Always Build via GitHub Actions

- **NEVER run local Gradle builds (`gradlew assemble*`, `gradlew test*`, etc.)** on this machine unless the user explicitly overrides this rule. Local Gradle caches consume ~7+ GB on `C:` and have been intentionally deleted.
- **Always build APKs via GitHub Actions** (`techyhafiz/callpilot`, remote `callpilot`):
  1. Commit changes locally on `main` (never committing `local.properties`, `app/google-services.json`, or `firebase-service-account.json`).
  2. Push to `callpilot main` (`git push callpilot main`), which automatically triggers `.github/workflows/android-release.yml` (`foss` flavor with FCM `GOOGLE_SERVICES_JSON` secret + bundled Call Audio Bridge `scrcpy-server`).
  3. Download the artifact with `gh run download <RUN_ID> --repo techyhafiz/callpilot -n CallPilot-foss-release-unsigned`, sign locally with Android SDK `apksigner.bat` using `~/.android/debug.keystore`, and install via `adb -s <serial> install -r`.
