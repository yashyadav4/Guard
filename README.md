# AppBlocker (Guard)

An offline, privacy-first Android focus app built with **Kotlin** and **Jetpack Compose** that tracks and blocks **Instagram Reels**, **YouTube Shorts**, and full-app usage across **Instagram, YouTube, Reddit, and X (Twitter)**—both in the native apps and in mobile browsers.

No accounts, no servers, and no `INTERNET` permission. All usage data, limits, and settings stay locally on your device.

---

## Features

- **Section-level blocking (Reels & Shorts)** — Limit short-form feeds separately from DMs, search, or regular videos (`Instagram Reels`, `YouTube Shorts`).
- **Full-app & browser blocking** — Enforces daily limits on **Instagram**, **YouTube**, **Reddit**, and **X (Twitter)** across native apps, split-screen/pop-up windows, Picture-in-Picture, and installed browsers (Chrome, Brave, Edge, Samsung Internet, Firefox, Opera, Vivaldi, DuckDuckGo, Kiwi, Via, plus generic fallback URL detection).
- **Separate or Combined timer modes** — Set individual limits per app/section or a single shared daily pool across all enabled apps.
- **Rotary Daily History dial** — Browse up to **60 days** of local usage history with a haptic dial and per-app breakdowns.
- **Full-screen Lock Shield overlay** — Covers blocked apps/sites with a dark lock screen, pauses media playback, and redirects blocked browser tabs away.
- **Friend PIN Lock & anti-tamper protection** — Locks timer/mode/reset/payment-app edits behind a SHA-256-hashed PIN, bounces out of AppBlocker's Accessibility Detail / App Info / Uninstall pages in Settings, and masks only AppBlocker's row in **Appear on top** lists so other apps remain usable.
- **Payment app pause & auto-resume** — Temporarily disables the accessibility service so UPI/banking apps that reject accessibility services can run, with an optional auto-resume monitor when you leave the payment app.

---

## Tech Stack & Requirements

- **Android:** `minSdk 24` (Android 7.0+) / `targetSdk 37` / `compileSdk 37`
- **Language & UI:** Kotlin `2.2.10`, Jetpack Compose (BOM `2026.02.01`), Material 3
- **Build:** AGP `9.5.3`, Java 11 with core library desugaring (`desugar_jdk_libs 2.1.5`)
- **Application ID:** `com.yy.guard`

---

## First-Time Setup (On Device)

Open **AppBlocker → Shield** and enable:

1. **Accessibility Engine** — Required to detect Reels/Shorts, browser URLs, and app switches.
2. **Lock Shield Overlay** (*Appear on top*) — Displays the lock screen over blocked apps/sites and shields AppBlocker's row in Settings while pinned.
3. **Background Battery** (*Unrestricted*) — Prevents OEM battery savers (such as Samsung One UI) from killing the service.
4. **Friend PIN** *(optional)* — Locks limits, app toggles, timer resets, payment-app selection, and Settings tampering protection behind a PIN.

---

## Paying with Google Pay, PhonePe & Banking Apps

Many UPI and banking apps refuse to run while an accessibility service is enabled. AppBlocker includes a **Pause for payment** workflow (available in **Shield → Pause for payment** and as a **Quick Settings tile**).

### Without `adb` (Manual mode)
- Works when **Friend PIN is OFF**.
- Tap **Pause now** (or the **Pause for payment** Quick Settings tile), pay, then turn **AppBlocker** back on in **Settings → Accessibility**.
- Auto-pause and auto-resume are disabled in this mode, and pausing is blocked while Friend PIN is ON (so the lock can't be bypassed permanently).

### With `adb` (One-time setup for Auto-Pause & Auto-Resume)
To let AppBlocker pause automatically when a payment app opens and turn itself back on afterwards, grant `WRITE_SECURE_SETTINGS` once over USB debugging:

1. Enable **Developer options → USB debugging** on your phone and connect it via USB.
2. Install AppBlocker first, then run from a terminal:
   ```powershell
   adb shell pm grant com.yy.guard android.permission.WRITE_SECURE_SETTINGS
   ```
   On Windows, if `adb` is not on your `PATH`, use the full SDK path (for example):
   ```powershell
   D:\SDK\platform-tools\adb.exe shell pm grant com.yy.guard android.permission.WRITE_SECURE_SETTINGS
   ```
   *(No output means it succeeded.)*
3. Confirm **Shield → Pause for payment** shows **Auto-resume on**.
4. **Turn USB debugging back off** on your phone (many banking apps also reject USB debugging).

> **Note:** Updating over an existing install (signed with the same key) keeps this grant. Uninstalling removes it. Switching between a Debug APK and a signed Release APK requires an uninstall because their signatures differ, so re-run the command once after installing the Release APK.

### Optional: Auto-Resume When Leaving the Payment App
Once auto-resume is enabled, you can also tap **Resume on leaving payment app → Enable** inside **Shield → Pause for payment** to grant **Usage access** (no `adb` required). A lightweight foreground monitor runs **only during payment pauses** and resumes AppBlocker:

- **Immediately** if you open a tracked app (`Instagram`, `YouTube`, `Reddit`, `X`).
- **~10 seconds** after you leave the payment app for Home or another app *(holds through keyboards, system UI, and biometric/credential prompts mid-payment)*.
- **~3 seconds** after locking the screen.
- **After 5 minutes** max (fallback `AlarmManager` timer, also checked on reboot, app update, and clock changes).

### Customizing Payment Apps
Defaults include **Google Pay (India)**, **Google Wallet**, **PhonePe**, **Paytm**, and **BHIM**. Tap **Apps** inside **Shield → Pause for payment** to search and toggle any installed bank/UPI app (apps supporting `upi://pay` are badged and listed near the top). Tracked social apps and AppBlocker itself can never be added, and editing is locked when Friend PIN is ON.

> **Tip:** If a payment app still warns right after auto-pause, swipe it closed from **Recents** and reopen it (some payment apps cache their security check at launch).

---

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml                  # Permissions, <queries>, service & receiver declarations
├── java/com/yy/guard/
│   ├── MainActivity.kt                  # Tabbed UI (Status, History, Timers, Shield) & dialogs
│   ├── GuardComponents.kt               # Rotary dial, sliders, nav bar, icons & haptics
│   ├── GuardStore.kt                    # SharedPreferences state, limits, Friend PIN & 60-day history
│   ├── GuardAccessibilityService.kt     # Session/deadline engine, Settings watchdog & triggers
│   ├── SectionDetector.kt               # Instagram Reels & YouTube Shorts window-scoped detection
│   ├── BrowserDetector.kt               # Fast URL bar inspection across major mobile browsers
│   ├── GuardOverlayManager.kt           # Full-screen lock overlay & Settings row shield
│   ├── PaymentPause.kt                  # Payment pause, auto-resume, QS tile & exit monitor service
│   ├── Guardfont.kt                     # Silkscreen (clock numbers) + sans-serif UI typography
│   └── ui/theme/                        # Material 3 dark theme palette & typography
└── res/
    ├── xml/accessibility_service_config.xml
    ├── font/silkscreen_bold.ttf
    └── drawable-nodpi/                  # Adaptive foreground & monochrome themed icons
```

---

## Building

### Debug build
Open the project in **Android Studio** and run the `app` configuration (or `:app:assembleDebug`).

### Signed Release APK
[app/build.gradle.kts](app/build.gradle.kts) automatically reads optional signing credentials from a gitignored `keystore.properties` file in the project root:

```properties
storeFile=appblocker-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=appblocker
keyPassword=YOUR_KEY_PASSWORD
```

Build via **Build → Generate Signed App Bundle or APK → APK** in Android Studio, or run `:app:assembleRelease` once `keystore.properties` and your `.jks` file exist locally.

> **Important:** Never commit `*.jks`, `*.keystore`, `keystore.properties`, or `app/release/`. All of them are excluded in [.gitignore](.gitignore). Back up your keystore and password safely—you need them to sign future updates for `com.yy.guard`.

---

## Privacy

- All tracking, history, PIN hashing (SHA-256), and payment-app preferences are stored strictly on-device in `SharedPreferences`.
- The app does **not** request `INTERNET` and sends no telemetry or usage data anywhere.
- The Accessibility Service inspects only window/view IDs needed to detect Reels/Shorts, browser URLs for tracked sites, and AppBlocker's own rows in Settings while Friend PIN is enabled.
