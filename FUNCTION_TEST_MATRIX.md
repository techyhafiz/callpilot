# CallPilot 1.9.0 test index

These 28 Kotlin test classes declare 246 tests. The same test sources run for Core, Foss and Gplay. Use [the test report](TEST_REPORT.md) for actual run counts and [the device checklist](INTERACTION_TEST_MATRIX.md) for hardware checks.

Each link opens the executable test source. The final column gives one example per class. Names refer to functions in the linked files.

| Suite | Tests | Example method |
| --- | ---: | --- |
| [GeminiLiveSetupTest](app/src/test/kotlin/com/callpilot/phone/ai/GeminiLiveSetupTest.kt) | 22 | `buildSetupFrameConfiguresLowLatencyVadNonBlockingToolsAndOmitsThinkingConfig` |
| [JarvisAgentAndTrainingTest](app/src/test/kotlin/com/callpilot/phone/ai/JarvisAgentAndTrainingTest.kt) | 5 | `trainingRulesAndAliasesPersistAndInjectIntoLiveCallPrompt` |
| [PersonaAndEtiquetteTest](app/src/test/kotlin/com/callpilot/phone/ai/PersonaAndEtiquetteTest.kt) | 7 | `resolveEffectiveCallProfileFollowsContactThenGroupThenUnknownThenGlobalHierarchy` |
| [Phase1SttEngineTest](app/src/test/kotlin/com/callpilot/phone/ai/Phase1SttEngineTest.kt) | 25 | `ultraDspCleansNoisySpeechAndRestorePresenceProducesValidPcm` |
| [CallExtensionsAndAudioTest](app/src/test/kotlin/com/callpilot/phone/extensions/CallExtensionsAndAudioTest.kt) | 3 | `safeExtractTelNumberAndCallExtensionHelpersWork` |
| [ContactExtAndCanonicalPhoneTest](app/src/test/kotlin/com/callpilot/phone/extensions/ContactExtAndCanonicalPhoneTest.kt) | 5 | `containsWordHandlesAsciiUnicodePunctuationAndPartialWords` |
| [AccountUtilsTest](app/src/test/kotlin/com/callpilot/phone/helpers/AccountUtilsTest.kt) | 12 | `matches saved account by name and type` |
| [CallManagerTest](app/src/test/kotlin/com/callpilot/phone/helpers/CallManagerTest.kt) | 4 | `singleRingingCallLifecycleAndKeyedAcceptReject` |
| [CallNotificationManagerTest](app/src/test/kotlin/com/callpilot/phone/helpers/CallNotificationManagerTest.kt) | 3 | `getCallKeyIsUniqueAcrossDistinctCallInstancesWithSameHandle` |
| [ConfigAndSecurityTest](app/src/test/kotlin/com/callpilot/phone/helpers/ConfigAndSecurityTest.kt) | 4 | `getSpeedDialValuesRecoversGracefullyFromCorruptJson` |
| [ContactsCacheIndexTest](app/src/test/kotlin/com/callpilot/phone/helpers/ContactsCacheIndexTest.kt) | 3 | `canonicalPhoneNumberStripsFormattingAndIndiaPrefix` |
| [FrequentContactsRankerTest](app/src/test/kotlin/com/callpilot/phone/helpers/FrequentContactsRankerTest.kt) | 18 | `ranksByCallCount` |
| [FrequentContactsShortcutHelperTest](app/src/test/kotlin/com/callpilot/phone/helpers/FrequentContactsShortcutHelperTest.kt) | 18 | `publishesDialpadThenMostCalledContactsInOrder` |
| [RecentsGroupingTest](app/src/test/kotlin/com/callpilot/phone/helpers/RecentsGroupingTest.kt) | 8 | `groupsConsecutiveSameNumberSameDaySameDirection` |
| [SpecialCodeDispatcherTest](app/src/test/kotlin/com/callpilot/phone/helpers/SpecialCodeDispatcherTest.kt) | 4 | `classifyRecognizesSecretCodes` |
| [T9MatcherTest](app/src/test/kotlin/com/callpilot/phone/helpers/T9MatcherTest.kt) | 6 | `mapsLettersToStandardT9Digits` |
| [VcfExportImportTest](app/src/test/kotlin/com/callpilot/phone/helpers/VcfExportImportTest.kt) | 3 | `exportContactsReturnsFailWhenStreamIsNull` |
| [AudioRouteMappingTest](app/src/test/kotlin/com/callpilot/phone/models/AudioRouteMappingTest.kt) | 2 | `mapsTelecomAudioRouteConstants` |
| [CallScreenViewModelTest](app/src/test/kotlin/com/callpilot/phone/models/CallScreenViewModelTest.kt) | 1 | `transitionsThroughAllCallUiStatesAndConsumesSecondCallEvent` |
| [CallReceiversAndScreeningTest](app/src/test/kotlin/com/callpilot/phone/receivers/CallReceiversAndScreeningTest.kt) | 7 | `callActionReceiverValidatesCallKeyOnDeclineAndEndAndTogglesAudio` |
| [RecordingPathsAndShizukuTest](app/src/test/kotlin/com/callpilot/phone/recorder/RecordingPathsAndShizukuTest.kt) | 5 | `newRecordingFileSanitizesTraversalCapsLengthAndHandlesCollisions` |
| [ScrcpyProtocolAndConfigTest](app/src/test/kotlin/com/callpilot/phone/recorder/scrcpy/ScrcpyProtocolAndConfigTest.kt) | 5 | `codecAndSourceLookupsCoverAllEntriesAndRejectUnknown` |
| [ServerExtractorTest](app/src/test/kotlin/com/callpilot/phone/recorder/scrcpy/ServerExtractorTest.kt) | 11 | `good file is installed world-readable and temp file is removed` |
| [ContactEditorScreenTest](app/src/test/kotlin/com/callpilot/phone/ui/contacts/ContactEditorScreenTest.kt) | 7 | `new contact shows primary fields and reveals groups on demand` |
| [JarvisChatAndTrainingUiTest](app/src/test/kotlin/com/callpilot/phone/ui/JarvisChatAndTrainingUiTest.kt) | 7 | `fullChatRendersRichCardsConfirmationGatesToolTraceAndFeedbackActions` |
| [DialerMainViewModelTest](app/src/test/kotlin/com/callpilot/phone/ui/main/DialerMainViewModelTest.kt) | 4 | `savedStateHandleRestoresTabQueryFilterAndDialedNumber` |
| [RelayComposeUiTest](app/src/test/kotlin/com/callpilot/phone/ui/RelayComposeUiTest.kt) | 45 | `keypadScreenRendersKeysTriggersDigitsBackspaceSuggestionAndCall` |
| [CallPilotWidgetsTest](app/src/test/kotlin/com/callpilot/phone/widgets/CallPilotWidgetsTest.kt) | 2 | `jarvisWidgetModeBroadcastUpdatesConfigAndBuildsRemoteViews` |

## Run a smaller group

```sh
bash gradlew -PstripApiKeys=true :app:testCoreDebugUnitTest \
  --tests '*RelayComposeUiTest' --tests '*GeminiLiveSetupTest' --tests '*ContactEditorScreenTest'
```

The [earlier function map](https://github.com/techyhafiz/callpilot/blob/153fbee596059f54e8ad5762cfeda00e9ca223e7/FUNCTION_TEST_MATRIX.md) is retained for historical reference.
