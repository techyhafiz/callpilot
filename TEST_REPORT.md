# CallPilot 1.9.0 (43) verification report

[Application source](https://github.com/techyhafiz/callpilot/commit/7865729de059b2314a0f1b9e8b0e20f7ce0c04be) · [Core build](https://github.com/techyhafiz/callpilot/actions/runs/49813784288/attempts/2) · [Build and test matrix](https://github.com/techyhafiz/callpilot/actions/runs/49877044018) · [Test index](FUNCTION_TEST_MATRIX.md)

## Results

| Configuration | JVM, Robolectric and Compose | Failed / errors / skipped | Release assembly |
| --- | --- | --- | --- |
| [Core](https://github.com/techyhafiz/callpilot/actions/runs/49877044018/job/153702325436) | 246 passed across 28 suites | 0 / 0 / 0 | Passed |
| [Foss](https://github.com/techyhafiz/callpilot/actions/runs/49877044018/job/153702326093) | 246 passed across 28 suites | 0 / 0 / 0 | Passed |
| [Gplay](https://github.com/techyhafiz/callpilot/actions/runs/49877044018/job/153702326131) | 246 passed across 28 suites | 0 / 0 / 0 | Passed |

These are 246 distinct test methods run three times, totaling 738 executions. Only the Core APK was signed for distribution. The three builds share application and test sources. The expanded verification commit adjusts JaCoCo reporting paths and CI configuration. The release source itself also passed the Core suite.

The initial matrix requested unavailable release unit-test tasks. The corrected matrix runs the debug unit suites and assembles all release variants. There are no device instrumentation tests under `app/src/androidTest`. The separate installed-package test is described below.

## Signed APK

- File `CallPilot-1.9.0-core-release.apk`, 57,186,425 bytes. Application ID `com.callpilot.phone`, version 1.9.0, code 43. Release is non-debuggable.
- SHA-256 `6d598b233b8852a012470019d2930ce92d78b69f2b27e906a60a4c8f2361c590`
- Certificate SHA-256 `e18e5444ac6f2270c09ac1246b9cf8a9fe1588851d29530b00c6bf4a2c1fc39e`
- The encrypted key backup was reopened for signing and independently restored with JDK 21 keytool. The Actions artifact matched the locally signed APK byte for byte. Android build-tools verified one RSA-4096 signer under APK Signature Scheme v2 and rejected a one-byte modification. Package alignment passed. The first verification script expected a different signer label. The corrected parser checks the full fingerprint and signer count.
- The 1,711 ZIP entries passed CRC validation. The signed and unsigned payloads match. All four ARM64 shared libraries are uncompressed with 16 KB ZIP and ELF load alignment. This structural check does not exercise native code on a physical 16 KB device.

## Installed Android 16 test

[The signed release passed on an Android 16 emulator](https://github.com/techyhafiz/callpilot/actions/runs/49880589254). The x86_64 image advertised arm64-v8a support. The [test script](.github/scripts/smoke_android.py) installed no personal data and used no live API key.

1. Installed and launched the release. Confirmed the welcome page, skipped setup and found Home.
2. Opened Contacts without access to the address book, verified the permission prompt in the app, typed a test query and read it back.
3. Opened Keypad and checked Speed dial. Opened Jarvis, found Talk to Jarvis and selected Friendly from the voice list.
4. Opened Settings, checked Privacy & blocking, Appearance and Advanced. Force-stopped the app, relaunched, opened Jarvis and confirmed Friendly persisted. The crash buffer showed no CallPilot process crash.

The emulator setup needed an explicit shared AVD path. The Contacts check targets the editable control because the placeholder was absent from the hierarchy.

## Static analysis and coverage

- [Android Lint](https://github.com/techyhafiz/callpilot/actions/runs/49877044018/job/153702326514) passed for Core Debug and Core Release with the repository’s existing baseline. Each XML report contains zero errors, 707 warnings and three hint entries. The baseline was unchanged.
- **[Strict Detekt](https://github.com/techyhafiz/callpilot/actions/runs/49876442383/job/153700218715) failed.** The [comparison job](https://github.com/techyhafiz/callpilot/actions/runs/49877044156) counted 2,434 findings in [the previous source](https://github.com/techyhafiz/callpilot/commit/153fbee596059f54e8ad5762cfeda00e9ca223e7) and 2,571 in this revision, a net increase of 137. The largest increases were wildcard imports (+68), line length (+32) and numeric literals (+15). The comparison job records both reports and does not clear the failure.
- Core Debug JaCoCo measured 41.7% of lines (16,274 of 39,062), 28.6% of branches (9,428 of 32,962) and 44.3% of instructions (159,008 of 359,143) with the [configured exclusions](app/build.gradle.kts). These metrics exclude the separate emulator run.

## Reproduce the checks

Use JDK 21 and Android SDK 36. The [workflow](.github/workflows/android-checks.yml) also configures a Maven Central fallback for CI. Run from the repository root.

```sh
bash gradlew -PstripApiKeys=true :app:jacocoCoreDebugUnitTestReport :app:assembleCoreRelease
bash gradlew -PstripApiKeys=true :app:testFossDebugUnitTest :app:assembleFossRelease
bash gradlew -PstripApiKeys=true :app:testGplayDebugUnitTest :app:assembleGplayRelease
bash gradlew -PstripApiKeys=true :app:lintCoreDebug :app:lintCoreRelease
bash gradlew -PstripApiKeys=true :app:detekt
```

Inspect `app/build/test-results` and `app/build/reports`. For the published artifact, put Android SDK build-tools on your path and run the following in the download directory.

```sh
apk=CallPilot-1.9.0-core-release.apk
echo "6d598b233b8852a012470019d2930ce92d78b69f2b27e906a60a4c8f2361c590  $apk" | sha256sum -c -
apksigner verify --verbose --print-certs "$apk"
zipalign -c 4 "$apk"
aapt dump badging "$apk"
```

## Open device checks

No real SIM calls, carrier routing, Bluetooth hardware, paid API requests or personal contacts were used. Physical audio capture, handoff quality, provider credentials, recording, lock-screen behavior, accessibility and OEM background restrictions remain unverified. Use the [interaction checklist](INTERACTION_TEST_MATRIX.md) before relying on the dialer for daily calls.

[Previous audit report](https://github.com/techyhafiz/callpilot/blob/153fbee596059f54e8ad5762cfeda00e9ca223e7/TEST_REPORT.md)
