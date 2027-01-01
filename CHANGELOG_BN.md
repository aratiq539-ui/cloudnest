# CloudNest — পরিবর্তন তালিকা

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
