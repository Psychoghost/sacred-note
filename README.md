<div align="center">

# 🕯️ Sacred Note

**Notes worth keeping, sealed by candlelight.**

A fully offline, encrypted notes app for Android. No account. No cloud.
No telemetry. Just your notes — and a candle.

<img src="docs/hero.jpg" alt="Sacred Note icon — a candlelit parchment" width="280">

</div>

---

## ✨ Features

- 🔐 **Encrypted at rest** — every note lives in a SQLCipher database (AES-256),
  with the database key sealed by a hardware-backed **AndroidKeyStore** master key
  that can never be exported.
- 👆 **App lock** — fingerprint, password, or both. Biometric auto-prompt on launch,
  password as the fallback.
- 📥 **Keep import** — bring your notes over from Google Keep: `notes.json`,
  a full Google Takeout `.zip`, or plain `.txt` / `.md` files.
- 📤 **Portable export** — one JSON bundle with everything, ready to carry
  to a new phone.
- 🧯 **Recovery code** — 32 characters of pure entropy, generated locally.
  Forgot your password? Recover without losing a note. Keystore wiped?
  Recover without losing a note.
- 🌙 **100% offline** — zero network permissions. The only door out of your phone
  is a file you choose, in a picker you open yourself.
- 🕯️ **Icon** — candlelit parchment. Obviously.

---

## 🛡️ How the encryption works

```
┌─────────────────────────────────────────────────────┐
│  AndroidKeyStore (hardware-backed)                  │
│  └─ master key — non-exportable GCM handle          │
└──────────────┬──────────────────────────────────────┘
               │ wraps
   ┌───────────┼──────────────────────┐
   ▼           ▼                      ▼
db.key.enc  recovery.code.enc   (password hash
(random     (code sealed by     lives inside the
 32-byte    the master key,     encrypted DB)
 DB key)    never plaintext)
   │ wraps
   ▼
SQLCipher database — all your notes
```

- **Password** is a gate, not the cipher: a PBKDF2-HMAC-SHA256 hash
  (60k iterations) stored *inside* the encrypted database.
- **Recovery code** (v0.3.0): 32 SecureRandom bytes → Crockford base32
  (no ambiguous `I`/`L`/`O`/`U`), 8 groups of 4. The code derives a wrap key
  with PBKDF2 (210k iterations) that wraps *its own copy* of the DB key,
  verified against an AES-GCM check blob — so the app can confirm a code
  **without ever knowing what it is**. Regenerating a code instantly
  invalidates the old one.
- **Keystore-loss insurance:** the recovery code can rebuild the wrapped DB
  key even if the master key is gone (until automated export/import lands).

**Honest threat model:** strong protection against a stolen phone, a cloned
database file, and casual snooping. A rooted device with the fingerprint
still enrolled is out of scope — as it is for every Android keystore app.

---

## 🔨 Building

Requirements: JDK 21, Android SDK (platform-tools).

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## 📜 Changelog

| Version | What happened |
|---------|---------------|
| **v0.1.1** | 🐛 Fixed launch crash — keystore GCM IV handling + native lib load |
| **v0.1.0** | 🎂 First commit: offline, local-first encrypted notes |
| **v0.2.0** | ⚙️ Unified Settings menu, Keep import, JSON export, app lock + biometrics |
| **v0.3.0** | 🧯 Recovery code — forgot-password reset + keystore-loss insurance |
| **v0.3.3** | 📥 Fixed Google Keep import — lost activity result + html sidecar double-count |
| **v0.4.0** | 🔐 Encrypted backups — password-protected JSON export and import |
| **v0.4.1** | 🔏 Release build signed with a dedicated keystore — F-Droid submission prep (metadata + screenshots) |

## 🗺️ Roadmap

- [ ] Automated export/import — a real path to a new phone
- [ ] Search & tags
- [ ] Note pinning and favorites
- [ ] Encrypted backup reminders

## 📄 License

GNU General Public License v3.0 — see [LICENSE](LICENSE).

---

<div align="center">

*Built by Raphy & Rodney ⚡ on a Nothing Phone 3 and a lot of adb.*

</div>
Disclosure - This project was Ai assisted to speed up the work
