# CallPilot 1.9.0 developer guide

The dialer runs in native Android activities and Jetpack Compose. The public name is CallPilot. Several internal files still use Relay or Phonexa for compatibility. See [first-run instructions](README.md) and [verification results](TEST_REPORT.md).

## Screen map

Paths below are relative to [the application package](app/src/main/kotlin/com/callpilot/phone/). The Activity and view models supply Android data and callbacks. Call controls depend on Telecom state and permissions.

| Surface | Where to start | Behavior to preserve |
| --- | --- | --- |
| First launch | [PhonexaSetupWizard](app/src/main/kotlin/com/callpilot/phone/ui/ai/PhonexaSetupWizard.kt) | Welcome, connect Jarvis, choose defaults and caller exceptions. Skip setup keeps the dialer accessible. |
| Home | [RecentScreen](app/src/main/kotlin/com/callpilot/phone/ui/main/RecentScreen.kt), [DialerMainViewModel](app/src/main/kotlin/com/callpilot/phone/ui/main/DialerMainViewModel.kt) | Search and filter recent calls, open details, review Jarvis summaries when available. |
| Contacts | [ContactsScreen](app/src/main/kotlin/com/callpilot/phone/ui/main/ContactsScreen.kt), [profile](app/src/main/kotlin/com/callpilot/phone/ui/contacts/ContactProfileScreen.kt), [editor](app/src/main/kotlin/com/callpilot/phone/ui/contacts/ContactEditorScreen.kt) | Find or edit a person, review their history and manage caller rules. |
| Keypad | [KeypadScreen](app/src/main/kotlin/com/callpilot/phone/ui/main/KeypadScreen.kt) | T9 suggestions, digits, deletion and speed dial. |
| Jarvis | [AssistantScreen](app/src/main/kotlin/com/callpilot/phone/ui/main/AssistantScreen.kt), [JarvisChatSheet](app/src/main/kotlin/com/callpilot/phone/ui/ai/JarvisChatSheet.kt) | Talk or chat, review schedules, request an outbound call, manage memory and change preferences. Confirm the intended recipient and instructions before initiating an AI call. |
| Settings | [PhonexaSettingsScreen](app/src/main/kotlin/com/callpilot/phone/ui/settings/PhonexaSettingsScreen.kt) | Jarvis, Calls, Contacts, Privacy & blocking, Appearance and Advanced. Search for a setting directly. Advanced contains AI credentials and audio diagnostics. |
| Calls | [CallActivity](app/src/main/kotlin/com/callpilot/phone/activities/CallActivity.kt), [RelayCallScreens](app/src/main/kotlin/com/callpilot/phone/ui/call/RelayCallScreens.kt) | Incoming answer and decline, Jarvis, waiting calls, active controls, route selection, keypad, recording, captions and hang-up. |
| AI handoff | [AiCallSessionManager](app/src/main/kotlin/com/callpilot/phone/ai/AiCallSessionManager.kt), [live overlays](app/src/main/kotlin/com/callpilot/phone/ui/ai/AiCallLiveOverlays.kt) | Coordinate audio, session state, live text and handoff. Test on the target device with a consenting caller. |

## Preference behavior

[Voice picker](app/src/main/kotlin/com/callpilot/phone/ui/ai/GeminiVoicePickerSheet.kt) displays labels from [AiSettingsStore](app/src/main/kotlin/com/callpilot/phone/ai/AiSettingsStore.kt). [AiVaultStore](app/src/main/kotlin/com/callpilot/phone/ai/AiVaultStore.kt) updates the active persona. Keep the provider identifiers stable when changing the UI text.

| Visible name | Stored voice | Visible name | Stored voice |
| --- | --- | --- | --- |
| Calm (default) | Charon | Friendly | Puck |
| Gentle | Aoede | Bright | Kore |
| Deep | Fenrir | Expressive | Leda |
| Direct | Orus | Smooth | Zephyr |

Jarvis can use a caller-specific profile or group preference. Check these overrides when the voice or language on a call differs from the default. Timed modes and scheduled calls have separate owners in [ModeScheduleManager](app/src/main/kotlin/com/callpilot/phone/ai/ModeScheduleManager.kt) and [ScheduledAiCallScheduler](app/src/main/kotlin/com/callpilot/phone/ai/ScheduledAiCallScheduler.kt).

## Build and release

[Gradle configuration](app/build.gradle.kts) uses Android SDK 36, minimum API 26, JVM target 17. CI runs with JDK 21. Release builds enable R8 and resource shrinking. The Core flavor leaves out scrcpy-server. Its [importer](app/src/main/kotlin/com/callpilot/phone/helpers/ScrcpyServerImporter.kt) checks the expected server. Foss and Gplay download and verify the pinned asset at build time. See [versions](gradle/libs.versions.toml), [license](LICENSE) and [notices](NOTICE).

1. Increment version code and name in [gradle.properties](gradle.properties). Run the [test commands](TEST_REPORT.md) against the intended commit.
2. For a local signed build, provide `SIGNING_STORE_FILE` as an absolute path and load `SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD` and `SIGNING_KEY_PASSWORD` through your private environment. Check for an existing local keystore properties file first, as it takes precedence. Keep the release key and passwords outside the repository and logs.
3. Run `bash gradlew -PstripApiKeys=true :app:assembleCoreRelease`. Find the result under `app/build/outputs/apk/core/release/`. Check the certificate with `apksigner verify --verbose --print-certs` and verify the package with `aapt dump badging`. Keep the same signing identity for updates.
4. Build 43 used a separate [unsigned build](.github/workflows/android-release.yml) and offline signing. The [verification job](.github/workflows/verify-apk.yml) reconstructs this exact APK from the unsigned artifact and its public signature. Both file digests and the certificate must match. The signature cannot be reused for changed bytes. The Actions artifact has limited retention. Keep the published APK for comparison.

Public signing certificate SHA-256 for build 43

```text
e18e5444ac6f2270c09ac1246b9cf8a9fe1588851d29530b00c6bf4a2c1fc39e
```

## Earlier engineering records

The [previous guide](https://github.com/techyhafiz/callpilot/blob/153fbee596059f54e8ad5762cfeda00e9ca223e7/PROJECT_DOCUMENTATION.md) describes an older UI. Historical audit and compliance documents describe their original review scope. Use the current test report for evidence about this build.
