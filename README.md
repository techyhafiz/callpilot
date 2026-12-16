<p align="center">
  <img src="graphics/icon.svg" width="140" height="140" alt="CallPilot Icon">
</p>

<h1 align="center">CallPilot</h1>

<p align="center">
  <b>Smart Android Dialer &amp; Jarvis AI Call Assistant</b>
</p>

---

[Download CallPilot 1.9.0 Core](https://github.com/techyhafiz/callpilot/releases/download/v1.9.0/CallPilot-1.9.0-core-release.apk) · [Release notes](https://github.com/techyhafiz/callpilot/releases/tag/v1.9.0) · [Test results](TEST_REPORT.md)

CallPilot combines an Android dialer with an optional voice assistant. Browse recent calls on **Home**, manage people in **Contacts**, use T9 on **Keypad**, or open **Jarvis** to talk, chat and choose how calls are handled.

## Install and set up

1. Install the signed Core APK on Android 8.0 or later. The 1.8.1 GitHub debug build uses `com.callpilot.phone.debug`. The release uses `com.callpilot.phone` and installs alongside it. Keep the old app until you’ve checked your data. App settings, private notes, keys and recordings do not automatically transfer between packages.
2. Select the release as the default phone app when prompted if you want it to manage calls. Grant contacts and call permissions for the features you use. You can skip Jarvis setup.
3. For AI features, open **Jarvis → Connect Jarvis** or **Settings → Advanced → AI services and call audio**. Supply your own Gemini key. Groq is optional. AI services can receive audio and text. Use test data first.
4. Tap **Jarvis → Voice** to choose a voice. **Personality**, **Language** and **Answering mode** are nearby. A caller or group rule may override the default.
5. For live SIM audio, follow the call bridge setup and test it on your phone. Support depends on the device and permissions. Core omits the scrcpy server. Recording setup can import the matching server. Obtain consent before recording or sharing call audio.

## Build and verify

Use JDK 21, Android SDK 36 and the Gradle wrapper. The Android bytecode target is Java 17.

```sh
bash gradlew -PstripApiKeys=true :app:testCoreDebugUnitTest :app:assembleCoreRelease
```

Without private signing credentials the local release output is unsigned. The debug build has its own package ID. See the [project guide](PROJECT_DOCUMENTATION.md) for build variants and signing, the [interaction checklist](INTERACTION_TEST_MATRIX.md) for device tests and the [changelog](CHANGELOG.md) for changes.
