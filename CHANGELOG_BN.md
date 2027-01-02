# CloudNest — পরিবর্তন তালিকা

## 2.4.0
- Premium UI/UX redesign (unique professional look):
  - Gradient hero header: app icon, "CloudNest" title, tagline, gold ✦ PRO chip এবং live connection status card।
  - Navigation এখন pill-shaped chips (⌂ Home / ▦ Files / ☁ Backup / ◷ History / ⚙ Settings)।
  - প্রতিটি section-এ title + subtitle সহকারে পরিষ্কার hierarchy; বাটনগুলোতে icon glyph (🔐 ☁ ✦ ⚡ ♥ ইত্যাদি)।
  - Primary বাটন gradient (accent → accent_dark), 16dp radius, 54dp height; secondary বাটন সাদা panel-এর ওপর outlined, 52dp height।
  - নতুন color palette: light (#EEF3F9 bg, #0B84FF accent) ও dark (#050D18 bg, #4DB2FF accent) — দুটো theme-এই premium contrast।
  - Search field এখন rounded panel-এর ভেতরে; main content panel 22dp radius, বেশি padding ও line spacing।
- কোনো কার্যকারিতা পরিবর্তন হয়নি: সব ৬১টি view ID আগের মতোই অক্ষত, সব ফিচার (vault, Bot cloud, TDLib, AI/CRM automation) আগের মতো কাজ করবে।

## 2.3.1
- Code review + optimization: AiAgentEngine ও InboxAutomationEngine rewrite।
  - Settings snapshot: প্রতি run-এ একবার মাত্র settings পড়া হয় (আগে প্রতি message-এ SharedPreferences lookup)।
  - Contacts একবার load করে in-memory map-এ আপডেট, শেষে একবার saveContacts (আগে প্রতি message-এ full JSON read+write)।
  - History প্রতি chat-এ একবার load করে reply/scoring/memory-তে reuse (আগে ৩ বার disk read)।
  - Memory+tags এখন ONE AI call (AiClient.summarizeAndTag, JSON) — আগের ২টি sequential call-এর বদলে; ছোট chat (<3 turn)-এ memory refresh skip করে token বাঁচায়।
  - Reply + lead analysis একই turn-এ একটি call share করে; offset প্রতি message-এ save হয় (crash-এ replay নেই)।
  - Outbound queue: সব status change একবারে updateTasks দিয়ে লেখা; ব্যর্থ send-এ exponential backoff (nextAttemptAt)।
  - Broadcast batch: enqueueTasks দিয়ে এক read + এক write; TTS/voice temp file পাঠানোর পর delete।
  - MainActivity.aiReplyInternal এখন AiAgentEngine-এ delegate করে (duplicate logic সরানো হয়েছে)।
- ZIP structure: এখন সব ফাইল ZIP root-এ সরাসরি থাকে (আলাদা CloudNest-2.0.0 ফোল্ডার নেই)।

## 2.3.0
- AI Agent + CRM-এর সাথে Telegram ইনবক্স অটোমেশন: InboxAutomationEngine (poll → CRM store → welcome → AI auto-reply → lead scoring → follow-up → outbound queue), AiAgentEngine (এক জায়গায় system prompt + memory/tags + voice reply), InboxAutomationWorker (WorkManager ~15 min, network+battery constraints, backoff)।
- Lead pipeline: stage (new→engaged→qualified→interested→customer→closed), AI score 0-100, summary ও tags — CRM lead pipeline বাটনে দেখা যায়।
- Follow-up: প্রতি লিডে সর্বোচ্চ ৩টি, interval সেটিংযোগ্য (default ২৪ ঘণ্টা), quiet hours (default 23:00–07:00) চলাকালে কোনো পাঠানো হয় না।
- Outbound queue: broadcast queue করে রাখা হয়, background/manual run-এ retry (সর্বোচ্চ ৩ attempt) সহ পাঠানো হয়।
- UI: Inbox automation ON/OFF, Run now, CRM lead pipeline, Automation settings, Queue broadcast, Automation status বাটন।
- আগের সবকিছু অক্ষত: local AES-GCM vault, Bot API cloud backup, TDLib Saved Messages কোড, Health/Permissions।

## 2.2.0
- TDLib integration: TdlibClient (JSON interface, auth, getMe, Saved Messages chat, document/text send), TdlibSavedMessagesEngine (SHA-256 + verification + manifest, একই safety contract), TdlibAuthFlow state helper।
- UI: Telegram personal login (api_id/api_hash/phone), code/2-step password entry, Saved Messages upload, TDLib status। api_hash Keystore-encrypted।
- CI fix: setup-android সরিয়ে runner-এর preinstalled sdkmanager ব্যবহার + license hash সরাসরি লেখা (নতুন cmdline-tools 20.x license prompt-এ আটকে যাওয়া সমস্যার fix), setup-java v5।
- Native libtdjson.so এখনো APK-তে যোগ করতে হবে (README-র TDLib setup ধাপ) — না থাকলে অ্যাপ স্পষ্ট বার্তা দেখায়, Bot API আগের মতোই কাজ করে।

## 2.1.0
- Health and permissions স্ক্রিন: All Files Access, Photos/Videos/Audio permission, Telegram connection, auto-backup ও delete-after-backup status, battery/autostart নির্দেশনা, "In Telegram" কাউন্ট।
- All Files Access ও media permission বাটন (সিস্টেম স্ক্রিন খোলে)।
- DeviceScanner: MediaStore থেকে পুরো ডিভাইস লাইব্রেরি (ছবি/ভিডিও/অডিও/ডকুমেন্ট) স্ক্যান।
- Scan device বাটন: waiting files category অনুযায়ী গণনা।
- Backup ALL waiting files: সব pending approved ফাইল একবারে Telegram cloud-এ upload (progress + verification + optional delete)।
- Automatic backup: WorkManager দিয়ে প্রতি ~15 মিনিটে background scan+upload (network/battery constraints + retry)।
- Manifest-এ READ_MEDIA_* ও REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission।

## 2.0.0
- আগের 1.3.2 local সিস্টেম সম্পূর্ণ অক্ষত (AES-GCM local vault, category approval, duplicate finder, restore, biometric test, light/dark theme)।
- আসল Telegram Bot API cloud backup: BotFather token দিয়ে connect, cloud chat বাছাই, progress সহ upload, SHA-256 + message/file_id/size verification, local manifest + Telegram-এ manifest JSON পাঠানো।
- Verified upload-এর পর optional device-file delete (SAF অনুমতি থাকলেই)।
- Inbox sync (getUpdates), contact/CRM store, conversation view, manual reply।
- AI agent (BYOK, OpenAI-compatible): persona, manual/auto reply, per-contact toggle, AI memory summarization, tag suggestion।
- Voice note STT (transcribe) ও TTS (voice reply); emoji picker ও premium custom_emoji_id সাপোর্ট (Bot API-এর সীমায়)।
- Bot token ও AI key Android Keystore দিয়ে encrypted করে রাখা হয়।
- Personal account (TDLib) login-এর settings/UI কাঠামো তৈরি; native TDLib পরের ধাপ।

## 1.3.2
- Gradle launcher-এ wrapper-JAR/system-Gradle fallback যোগ।
- GitHub Actions-এ push, pull request এবং manual APK/AAB build workflow।
- CI-তে wrapper JAR না থাকলে Gradle 8.9 দিয়ে official wrapper generate করার ধাপ।
- Premium blue/white UI এবং runtime light/dark mode switching।
- File category detection, selected-file size display এবং category approval check।
- Duplicate hashing main thread থেকে সরানো এবং error handling উন্নত করা।
- Encrypted local backup-এর temporary write, verification এবং vault-size display।
- Activity log, preferences এবং build metadata-এর ছোটখাটো bug fix।

## সীমাবদ্ধতা (2.0.0)
Bot API দিয়ে personal Saved Messages পড়া যায় না — ওটার জন্য TDLib personal login লাগবে (পরের ধাপ)। Bot API দিয়ে voice call করা যায় না; voice note STT/TTS আছে। Scheduled background sync এখনো manual।
