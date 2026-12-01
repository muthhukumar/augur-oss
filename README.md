# Augur

A context-aware Android home screen that predicts the apps, shortcuts and widgets you are about to
need. Everything runs on the device; the app makes no network calls at all.

> [!IMPORTANT]
> **This is a self-hosted template, not a hosted service.**
>
> I built Augur for my own use and publish the source so you can run your own copy.
>
> - There is **no public instance**, no sign-up, and no account you can use.
> - I **do not provide** credentials, API keys, or access to anything of mine.
> - I **do not publish an APK** for general use. You build the app yourself.
> - It is provided **as-is**: no uptime, support, or update guarantee.
>
> Augur is fully offline, so there is nothing to connect. Build it, install it, set it as your home
> app.

**Status:** personal project. Android only, portrait phones. No accounts, no analytics, no network
permissions.

## What's inside

- **Home screen** — a context widget stack, a four-slot prediction row, a pinned dock and search.
  No app grid; the full A–Z list sits behind search.
- **On-device context** — event logging and context sampling into an encrypted Room database.
- **Prediction ladders L0–L4** — each behind a flag controlled by the built-in replay harness, so
  only models that prove themselves are turned on.
- **Beyond the basics** — follow-on suggestions, deep-action shortcut predictions, detected routines
  ("modes"), arrival/departure refresh, focus guardrails, cold-start seeding, a weekly scorecard and
  an opt-in notification boost.
- **Explainable** — "Why this?", one-tap corrections, swipe for ranks 5–8, widget pinning.
- **Measurement** — replay harness, metrics logging, ABAB experiment mode and data export.

**Non-goals:** icon packs, theming engines, folders, desktop grids, gesture-customisation menus,
cloud sync, accounts, ads, tablets and foldables, Play Store distribution.

## Architecture

```
Android app ──► encrypted Room database (events, context, predictions)
                 └─ on-device prediction engine
```

- Kotlin, Jetpack Compose, multi-module (`core/*`, `engine`, `feature`, `eval`, `benchmark`).
- No backend, no Firebase, no HTTP client, no analytics SDK.
- The app needs to be selected as the **default home app** to work as a launcher.

## Requirements

| | Required | Notes |
|---|---|---|
| JDK | 17 | Bundled with Android Studio |
| Android Studio | Latest stable | Or the command-line SDK |
| Android device | API 37+ (`minSdk` 37) | `targetSdk` 37 — a recent Android release is required |
| Gradle | 9.9.1 | Wrapper included |

## Build and install

```bash
git clone https://github.com/muthhukumar/augur-oss.git
cd augur-oss

# Recommended: change app/build.gradle.kts
#   applicationId = "com.muthukumar.augur"
# to something you own.

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release build, signed with **your** key — create a git-ignored `keystore.properties`:

```properties
storeFile=your-release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

then `./gradlew assembleRelease`.

After installing, open **Settings → Apps → Default apps → Home app** and choose Augur. Without that
it cannot act as a launcher.

## First run

1. Set Augur as the default home app.
2. Grant the permissions onboarding asks for. These are what make predictions possible — usage
   access is the important one.
3. Use the phone normally for a few days. The early rungs are deliberately conservative.
4. Open **Settings → Experiments** to see the replay harness and turn higher rungs on individually.

## Configuration

There are no keys or server settings. All tuning is in the app's own settings and in the feature
flags that gate each prediction rung.

App name and icon live in `app/src/main/res/values/strings.xml` and `app/src/main/res/mipmap-*`.
Change them if you distribute your build, so people do not confuse it with mine.

## Data ownership

- **You own your data.** Events, context samples and predictions stay in the app's encrypted
  database on the device.
- Nothing leaves the phone. There is no sync, no backup and no upload.
- Uninstalling the app deletes the database. Use the built-in export first if you want to keep it.
- Because this is a launcher, it can see which apps you open. That is the point of the app, and the
  reason to build it yourself rather than install someone else's build.

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Home button opens the old launcher | Augur is not the default home app | Settings → Apps → Default apps → Home app |
| Predictions stay empty | Usage access not granted | Settings → Apps → Augur → Permissions |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Same app ID, different signing key | Uninstall the old app or change `applicationId` |
| `minSdk` error at install | Device below API 37 | Use a newer device or lower `minSdk` at your own risk |
| Gradle sync fails | Wrong JDK selected | Android Studio → Settings → Build Tools → Gradle → Gradle JDK → 17 |

## License

MIT. See [LICENSE](LICENSE). Bundled third-party assets and their licenses are listed in
[NOTICE](NOTICE).

The license covers the code. If you publish your own build, please use a different app name and
icon so users do not confuse it with mine.

## Security

This is a personal project published as a template. There is no server and no secret to protect.
If you find a security problem in the code, please report it privately with GitHub's
[private vulnerability reporting](../../security/advisories/new) rather than in a public issue.

## Contributing

This is a personal project published as a template. **I am not accepting pull requests or feature
requests**, and issues are not monitored. Fork it and make it your own. That is what it is for.
