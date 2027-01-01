# CloudNest 2.2.0 — Android Native Source

CloudNest is a Kotlin + XML Android backup workspace. Version 2.1.0 keeps the
complete 1.3.2 local system (AES-GCM local vault, category approval, duplicate
finder, restore, biometric test, light/dark theme) and adds real Telegram
cloud backup through the **Telegram Bot API**, an inbox/CRM, and a
bring-your-own-key AI agent (chat reply, voice-note STT/TTS, memory, tags).

> **Important honesty note (read this):** In 1.3.2 the Telegram features were
> test placeholders only — nothing ever uploaded anywhere. In 2.0.0 the cloud
> features work through a **bot** you create yourself (@BotFather). A bot
> **cannot** read your personal account's Saved Messages. Uploads go to the
> chat you choose (your own chat with the bot, or a private channel/group
> where the bot is admin). Personal-account login via TDLib (your own
> Saved Messages) requires the native TDLib library plus your own
> `api_id`/`api_hash` from my.telegram.org — the settings UI and flow are
> prepared in this build, the native login is the next step. Never paste
> OTPs, 2-step passwords or api_hash into chat/support messages.

## Project configuration

- Android Native: Kotlin + XML
- Application ID: `com.arx.cloudnest`
- Version: `2.2.0` (`versionCode = 220`)
- `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`
- JDK 17, Android Gradle Plugin 8.7.3, Gradle 8.9
- Local-first storage; no Firebase dependency
- New files: `TelegramBotClient.kt`, `AiClient.kt`, `CrmStore.kt`,
  `CloudBackupEngine.kt`, `SecureStore.kt`,
  `DeviceScanner.kt`, `AutoBackupWorker.kt`

## What is new in 2.2.0 — TDLib personal account (Saved Messages)

- **TdlibClient.kt**: JSON-interface wrapper around TDLib
  (`org.drinkless.tdlib.Client`), with @extra-correlated synchronous calls,
  `setTdlibParameters`, phone/code/password auth, `getMe`,
  Saved Messages chat resolution (private chat with self), document/text send.
- **TdlibSavedMessagesEngine.kt**: uploads a file to your own Saved
  Messages with the same safety contract as the Bot engine (SHA-256 before
  and after local copy, verify returned message id + document size, manifest
  locally + a manifest text message in Saved Messages, optional verified-delete).
- **TdlibAuthFlow**: authorization-state helper (waitPhone / waitCode /
  waitPassword / ready). OTP and 2-step password are typed on-device only,
  never stored or logged.
- **UI**: "Login with Telegram (api_id/api_hash/phone)", "Enter Telegram
  code / 2-step password", "Upload selected files to Saved Messages",
  "TDLib status". api_hash is stored Keystore-encrypted (SecureStore).
- **CI fix**: the Android SDK step no longer downloads a fresh
  cmdline-tools 20.x (which can stall on the license prompt — the likely
  cause of the failed run in the attached log, which was truncated before
  the actual FAILURE line). It now uses the runner's preinstalled
  sdkmanager, writes license hashes directly, and installs
  android-35/build-tools 35.0.0. setup-java bumped to v5.

### TDLib setup — the one native step you must do (honest note)

TDLib is a native C++ library; it cannot be compiled from Kotlin. To
enable real Saved Messages upload in the APK, add the official builds:

1. Download/build **libtdjson.so** for `arm64-v8a` (and `armeabi-v7a`):
   - Easiest: from the official TDLib Android example repo
     (github.com/tdlib/td — `example/android` uses prebuilt `libtdjson.so`),
     or build with the TDLib Android toolchain.
2. Copy them to:
   - `app/src/main/jniLibs/arm64-v8a/libtdjson.so`
   - `app/src/main/jniLibs/armeabi-v7a/libtdjson.so`
3. Add the generated Java classes `org.drinkless.tdlib.Client` (+ types)
   from the same example (`org.drinkless.tdlib.Client` is all this app
   reflects on; a full generated `TdApi.java` is optional).
4. Rebuild. Until then the app shows "TDLib native library not in this
   build yet" in TDLib Status and the Bot API path keeps working — no crash.

Get your own api_id/api_hash at my.telegram.org/apps. Never share OTP,
2-step password or api_hash in chat/support.

## What is new in 2.1.0 — automatic backup after permissions

- **Health and permissions screen** (like the screenshot you sent): shows
  All Files Access, Photos/Videos/Audio permission, Telegram connection,
  automatic-backup status, delete-after-backup status, battery guidance,
  and "In Telegram: N files uploaded, M removed" — all in one place.
- **Grant All Files Access** button (opens the system screen; turn ON
  "Allow access to manage all files") and **Allow Photos/Videos/Audio**
  button (runtime permission). Without these Android blocks scanning —
  that is why the old build showed 0 waiting files.
- **DeviceScanner**: scans the whole MediaStore library (images, videos,
  audio, documents/Downloads) — no more picking every file by hand.
- **Scan device** button counts waiting files by category.
- **Backup ALL waiting files now**: uploads every pending approved file
  to the chosen Telegram cloud chat with progress, verification and
  optional verified-delete.
- **Automatic backup (WorkManager)**: when ON, about every 15 minutes
  (online + battery-not-low) it scans and uploads new files in the
  background with retry/backoff. Set Battery to Unrestricted and allow
  Autostart (Xiaomi/Oppo/Vivo/Realme/Huawei/Samsung) or the phone may
  kill it — the Health screen links those settings.
- Manifest permissions now include READ_MEDIA_IMAGES/VIDEO/AUDIO and
  REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.

Why 2.0.0 showed "connected but nothing uploaded": the old build only
uploaded the *last hand-picked file* when you tapped upload, and with no
media permission the device library was invisible (scan = 0). 2.1.0 fixes
both: permission → scan → upload automatically.

## What is new in 2.0.0

### Telegram Bot cloud backup (works now, with your own bot token)
- Connect with a BotFather token (encrypted on-device via Android Keystore).
- Choose a cloud chat (your chat with the bot / a private channel with the bot as admin).
- Upload selected files with `sendDocument`, progress bar, SHA-256 computed
  before and after the local copy, and verification (message_id + file_id +
  size must match) before anything is marked successful.
- Every upload writes a manifest entry locally **and** sends a manifest JSON
  document to the same Telegram chat.
- Optional "delete device file after verified upload": only after
  verification succeeds, and only if Android SAF allows the delete.
- Cloud backup history / manifest viewer inside the app.

### Inbox + CRM
- Sync inbox with `getUpdates`; contacts, previews, timestamps are stored locally.
- Open a conversation, reply manually, see full history with direction/time.
- Per-contact AI memory, notes, tags, and AI on/off per contact.

### AI agent (bring your own key — OpenAI-compatible)
- Configure base URL + API key + model (OpenAI, OpenRouter, Groq, Gemini
  OpenAI-compat, any compatible gateway). Key is Keystore-encrypted.
- Persona/system prompt per your business.
- Manual "AI generate & send reply" and optional auto-reply on inbox sync
  (global toggle + per-contact toggle).
- Voice notes: incoming voice/audio is downloaded and transcribed (STT,
  default `whisper-1`); replies can be sent as voice notes (TTS, default
  `gpt-4o-mini-tts`, voice `alloy`).
- AI memory: after each AI reply the conversation is summarized into the
  contact's memory; tags can be suggested automatically.
- Emoji picker + optional premium `custom_emoji_id` prepended to AI replies
  (Bot API `custom_emoji` entity; Telegram may reject it for bots, in which
  case the app falls back to plain text).

## Still NOT implemented — do not treat these as working

- Personal Telegram account login / TDLib session: auth flow + Saved
  Messages engine are implemented in 2.2.0; the APK still needs the
  official libtdjson.so + org.drinkless.tdlib.Client classes dropped in
  (see 'TDLib setup' above) — without them the UI says so clearly and
  Bot API remains the working path.
- Telegram voice/video **calls** (the Bot API cannot place calls; voice
  *notes* via STT/TTS are supported instead).
- Scheduled background *inbox* sync (backup itself is scheduled in 2.1.0;
  inbox/AI auto-reply still runs on manual sync).
- Download/restore from cloud chat inside the app (files are in Telegram;
  open them in Telegram, or use the manifest file_id for a future restore).
- Full Bengali localization (UI strings are English; AI replies follow the
  customer's language).

## File-safety policy

- CloudNest never deletes a local original before the Telegram upload is
  verified (message + file_id + size + SHA-256 of the local copy).
- Local AES-GCM vault backups (1.3.2 system) are unchanged and still work
  offline. A vault backup lives in app-private storage; if app data is
  cleared or the Keystore key is lost it may become unreadable.
- Deleting the device original after cloud upload requires SAF delete
  permission; if Android denies it, the file simply stays and the manifest
  records `deletedLocal=false`.

## How to use the cloud features

1. In Telegram, message **@BotFather** → `/newbot` → copy the token.
2. Open your new bot and send `/start`.
3. In CloudNest: **Connect Telegram bot** → paste token → test.
4. **Sync inbox** once (this finds your chat), then **Choose cloud backup chat**.
5. Select files → **Upload selected files to Telegram cloud**.
6. (Optional) Turn on "Delete device file after verified upload" first if
   you want device cleanup after verification.
7. For AI: **AI agent settings** → paste your API key (OpenAI/OpenRouter/
   Groq…), model and persona → open a conversation → **AI generate & send reply**.

## Build

```bash
gradle wrapper --gradle-version 8.9 --distribution-type bin
./gradlew testDebugUnitTest assembleDebug
```

GitHub Actions (`.github/workflows/build-apk.yml`) builds debug APK on
push/PR to `main` and supports manual signed release APK/AAB with the usual
signing secrets. This source package was syntax-checked with `kotlinc`
for the pure-JVM clients; a full Android Gradle build must run in Android
Studio / AndroidIDE / GitHub Actions (no Android SDK in the authoring env).


## Inbox Automation (2.3.0)

1. BotFather token + AI API key সেট করুন (AI agent settings)।
2. "Automation settings" থেকে welcome / lead scoring / follow-ups / quiet hours ঠিক করুন।
3. "Inbox automation ON/OFF" বাটনে ON করলে WorkManager প্রতি ~15 মিনিটে background-এ sync + AI reply + follow-up + queue চালায়।
4. সঙ্গে সঙ্গে চালাতে "Run inbox automation now" চাপুন।
5. "CRM lead pipeline" বাটনে stage/score/tags দেখুন; "Queue broadcast" দিয়ে সব private contact-এ বার্তা queue করুন।

সীমা: Bot API pull-based (getUpdates) — push নয়, তাই periodic polling। Bot শুধু তাকেই বার্তা দিতে পারে যে bot-কে /start করেছে। Quiet hours-এ inbox জমা হয়, পাঠানো স্থগিত থাকে।
