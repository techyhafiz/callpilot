# CallPilot 1.9.0 interaction checks

These checks refer to the signed Core build. [Test results](TEST_REPORT.md) distinguish the installed APK from JVM and Robolectric checks. Test doubles can verify callbacks without placing a real call. The [test index](FUNCTION_TEST_MATRIX.md) links each suite.

## Automated behavior

| Flow | Action and expected result | Test owner |
| --- | --- | --- |
| Setup | Choose personas, groups and contact assignments during setup. | RelayComposeUiTest |
| Home | Filter recents, open a transcript, recover from an empty search and confirm before blocking. | RelayComposeUiTest, RecentsGroupingTest |
| Contacts | Reveal optional editor fields, choose a caller rule and restore group defaults. | ContactEditorScreenTest, RelayComposeUiTest, PersonaAndEtiquetteTest |
| Keypad | Enter digits, backspace, choose a T9 suggestion and clear one speed dial slot. | T9MatcherTest, RelayComposeUiTest |
| Jarvis | Open Talk, Chat, Memory and schedules. Require instructions and explicit confirmation for an AI call. Editing the number clears a stale contact selection. | RelayComposeUiTest, JarvisChatAndTrainingUiTest |
| Voice | Open samples, select a voice, reload persona preferences and check the voice used in the live session configuration. | RelayComposeUiTest, GeminiLiveSetupTest |
| Settings | Open the six categories, toggle 140 blocking and change home cards. | RelayComposeUiTest |
| Incoming and ongoing | Route answer and decline taps, exercise ongoing controls, cancel auto-answer and accept or decline urgent handoff. | RelayComposeUiTest, CallManagerTest, CallScreenViewModelTest |
| Waiting and routing | Simulate a second call and route changes. Check action keys against the targeted call. | CallManagerTest, CallReceiversAndScreeningTest, AudioRouteMappingTest |
| Recording | Validate filenames, error states, server hashes, temporary file cleanup and protocol parsing. | RecordingPathsAndShizukuTest, ServerExtractorTest, ScrcpyProtocolAndConfigTest |

## Physical device acceptance

All items below are pending. Use test contacts and consenting participants. Record the build hash, phone model, OS, SIM arrangement, steps and observed result. Avoid personal phone numbers, transcripts, keys and audio in public reports.

- [ ] On a Realme P1 running Android 16, install alongside the debug app. Confirm the release becomes the default phone app and that revoking permissions offers a recovery path.
- [ ] Check small and large text, TalkBack focus, cutouts, gesture navigation, keyboard overlap and landscape. Confirm End call stays reachable.
- [ ] Import a small test VCF. Edit a contact, change its caller rule, relaunch and verify the intended account and number.
- [ ] Place a normal call to a consenting tester. Check the SIM picker, DTMF, mute, speaker, wired and Bluetooth routes, hold, resume and end. Check a second incoming call and conference controls where supported.
- [ ] With the screen locked, verify incoming answer, decline, notification actions, interruption and return to an active call.
- [ ] With test credentials, verify voice preview, chat, microphone permission denial and recovery. Test real audio in both directions before enabling automated answering.
- [ ] Check a timed mode, an exception contact, scheduled cancellation, a restart and an urgent Jarvis handoff. Confirm no call occurs after cancellation.
- [ ] With permission, check recording setup, playback and deletion. Reboot, then recheck the bridge and recording status. Test loss of connectivity and a disconnect during handoff.

[Earlier interaction map](https://github.com/techyhafiz/callpilot/blob/153fbee596059f54e8ad5762cfeda00e9ca223e7/INTERACTION_TEST_MATRIX.md)
