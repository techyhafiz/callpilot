<p align="center">
  <img src="graphics/icon.svg" width="140" height="140" alt="CallPilot Icon">
</p>

<h1 align="center">CallPilot</h1>

<p align="center">
  <b>Smart Android Dialer &amp; Jarvis AI Call Assistant</b>
</p>

---

## About CallPilot

**CallPilot** is a clean, light-themed Android phone dialer and AI call assistant powered by Gemini Live &amp; local Android telephony.

### Key Capabilities

- **AI Call Screening &amp; Handling**: Answers, screens, and handles incoming callers using **Jarvis** (and custom caller personas/groups) with real-time transcripts, handoff alerts, and call summaries.
- **Self Call &amp; Jarvis Command Center**: Speak or chat directly with Jarvis to check missed calls, schedule modes (`Busy`, `Driving`, `Exam`, `Meeting`, `Sleep` with timed auto-revert), draft messages, and manage call rules.
- **Voice Audition &amp; Persona Studio**: Pick from 8 Gemini Live voices (`Charon` default) with sample dialog previews, custom personas, and per-contact or caller-group etiquette rules.
- **Call Bridge (Guided Auto-Setup)**: Seamless 1-time guided wireless debugging bridge setup for SIM call audio injection and capture.
- **Full Dialer &amp; Spam Protection**: Fast T9 keypad, recent call log with search &amp; filters, speed dial, contacts management, call recording, and unknown/140-telemarketer blocking.

---

## Setup &amp; API Keys

No API keys are bundled in this repository or release APK. After installing:

1. Open **CallPilot** -> **Jarvis / Settings** -> **AI Setup &amp; Persona**.
2. Add your own **Gemini API key** (and optional **Groq API key** for Whisper rescue STT).
3. Run **Auto-Setup Call Bridge (Guided)** to enable live SIM call audio.

---

## Building From Source

```bash
# Standard debug build (reads optional local.properties keys if present)
./gradlew :app:assembleCoreDebug

# Keyless APK build (strips all API keys from BuildConfig)
./gradlew :app:assembleCoreDebug -PstripApiKeys=true
```
