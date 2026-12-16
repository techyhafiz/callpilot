# CallPilot UI

The Android implementation lives in [app/src/main/kotlin/com/callpilot/phone](../app/src/main/kotlin/com/callpilot/phone). The files in this directory are the interactive design reference. Android uses Jetpack Compose, Android Telecom and the app’s existing data stores.

## Run the design reference

From the repository root, run the following command.

```sh
python3 -m http.server 8000 --bind 127.0.0.1 --directory future
```

Open [Jarvis](http://127.0.0.1:8000/#jarvis), [setup](http://127.0.0.1:8000/#setup), [incoming](http://127.0.0.1:8000/#incoming), [automatic answer](http://127.0.0.1:8000/#auto), [call waiting](http://127.0.0.1:8000/#waiting), [urgent handoff](http://127.0.0.1:8000/#urgent) or [summary](http://127.0.0.1:8000/#summary). Accept a sample call to see the connected controls. Preview calls and permission prompts are simulated. The preview saves its own choices in the browser.

## Native screens

Paths below are relative to [the phone package](../app/src/main/kotlin/com/callpilot/phone).

| Screen | Where to work | What to preserve |
| --- | --- | --- |
| Colours, typography, grouped rows, orb and sheets | [RelayTheme](../app/src/main/kotlin/com/callpilot/phone/ui/theme/RelayTheme.kt), [CallPilotDesign](../app/src/main/kotlin/com/callpilot/phone/ui/components/CallPilotDesign.kt), [RelayComponents](../app/src/main/kotlin/com/callpilot/phone/ui/components/RelayComponents.kt) | Readable status and navigation insets, text scaling and clear labels |
| Navigation, Home, Contacts and Keypad | [MainActivity](../app/src/main/kotlin/com/callpilot/phone/activities/MainActivity.kt), [main screens](../app/src/main/kotlin/com/callpilot/phone/ui/main) | Android call history, T9, SIM selection, confirmation and permissions |
| Jarvis and outgoing requests | [AssistantScreen](../app/src/main/kotlin/com/callpilot/phone/ui/main/AssistantScreen.kt), [JarvisChatSheet](../app/src/main/kotlin/com/callpilot/phone/ui/ai/JarvisChatSheet.kt), [ModeScheduleSheet](../app/src/main/kotlin/com/callpilot/phone/ui/main/ModeScheduleSheet.kt) | Separate reviewing from calling or scheduling. Keep answering modes distinct from scheduled outgoing calls |
| Setup, voices, language and caller rules | [Assistant UI](../app/src/main/kotlin/com/callpilot/phone/ui/ai), [AiSettingsStore](../app/src/main/kotlin/com/callpilot/phone/ai/AiSettingsStore.kt), [AiVaultStore](../app/src/main/kotlin/com/callpilot/phone/ai/AiVaultStore.kt) | Friendly voice labels map to API identifiers. Contact rules override group rules. Preserve individual mode exceptions |
| Incoming, waiting, connected, Jarvis takeover and urgent handoff | [CallActivity](../app/src/main/kotlin/com/callpilot/phone/activities/CallActivity.kt), [RelayCallScreens](../app/src/main/kotlin/com/callpilot/phone/ui/call/RelayCallScreens.kt), [AiCallLiveOverlays](../app/src/main/kotlin/com/callpilot/phone/ui/ai/AiCallLiveOverlays.kt) | Render the current Telecom and Jarvis session state. Only expose actions supported by the active call |
| Call summaries and follow-up | [AiCallDetailSheet](../app/src/main/kotlin/com/callpilot/phone/ui/ai/AiCallDetailSheet.kt), [RecentScreen](../app/src/main/kotlin/com/callpilot/phone/ui/main/RecentScreen.kt) | Show the matching call, keep notes local and require confirmation before a Jarvis follow-up |
| Contact profile, editor and history | [Contact screens](../app/src/main/kotlin/com/callpilot/phone/ui/contacts), [ContactDetailsActivity](../app/src/main/kotlin/com/callpilot/phone/activities/ContactDetailsActivity.kt), [ContactFullHistoryActivity](../app/src/main/kotlin/com/callpilot/phone/activities/ContactFullHistoryActivity.kt) | Use real contacts, including multiple numbers and account selection |
| Settings, speed dial, blocking and recordings | [Settings UI](../app/src/main/kotlin/com/callpilot/phone/ui/settings), [activities](../app/src/main/kotlin/com/callpilot/phone/activities) | Reflect saved values. Keep role requests, permission denials, recording consent and delete confirmation visible |

## Build and verify

Use JDK 21 and Android SDK 36. Run these commands at the repository root.

```sh
bash gradlew :app:assembleCoreDebug
bash gradlew :app:testCoreDebugUnitTest
```

The [branch workflow](../.github/workflows/future-android.yml) builds the Core debug variant and runs the JVM and Robolectric tests. It does not sign a release.

### Device checks before release

- Start with a fresh install. Decline optional permissions and finish setup. Reopen settings, grant access and check that the status updates.
- Change the voice, personality and language. Restart the app and switch between two personalities. Confirm that each remembers its own choices.
- Try the incoming screen in swipe and tap modes. Check call waiting, mute, hold, keypad tones, speaker, Bluetooth, SIM selection and ending a call on the target device.
- With consenting participants, check automatic answer cancellation, private guidance, live transcription, urgent handoff and taking a call back from Jarvis.
- Review an outgoing request and dismiss it. Confirm no call was made. Repeat with a future time, then change or cancel the scheduled call.
- Verify a summary against the correct recent call, save a note and reopen it. Check playback, seeking and deletion with a test recording.
- Repeat essential controls with larger text and a small landscape display. Check a long contact name and a contact with more than one phone number.
