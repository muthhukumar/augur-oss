# Augur Launcher — Implementation Spec v1

Nov 27, 2026 · @Muthu

## Name options

**Augur** is the working name in this spec. It's one word, about reading signs to foresee what's next, and it fits beside your other one-word app names. Renaming later only touches the app label and the package name.

| Name | Meaning | Fit |
| --- | --- | --- |
| Augur | One who reads signs to foresee what comes | Prediction is the product |
| Threshold | A doorway; also the confidence threshold that decides what is shown | Home is the doorway into the phone; quiet double meaning |
| Almanac | A yearly book of patterns: tides, seasons, routines | Hour-of-week routines are the core model |
| Hearth | The centre of a home | Warm, minimal, about "home screen" |
| Sextant | Navigation by reading the sky | Precise, instrument-like; context as position |
| Vesper | Evening; the moment before the next thing | Calm and distraction-free |

Before choosing, check the shortlist against the Play Store and existing launchers; this list hasn't been searched for conflicts.

## Scope

v1 is a complete, single-user Android home app that predicts apps, shortcuts and widgets on-device, measures itself, and turns on only the models that prove themselves. The reasoning behind every decision is in the [design doc](https://claude.ai/artifact/1WcJtoLFZvqRKXpTJQhnYC); this spec says what to build.

**In v1**

- A home screen with a context widget stack, a 4-slot prediction row, a pinned dock and search. No app grid; a full A–Z app list sits behind search.
- On-device event logging, context sampling and an encrypted Room database.
- Prediction rungs L0–L4, each behind a flag that the replay harness controls.
- Follow-on suggestions, deep-action (shortcut) predictions, detected routines ("modes"), arrival/departure refresh, focus guardrails, cold-start seeding, a weekly scorecard and a notification boost (opt-in).
- "Why this?", one-tap corrections, swipe for ranks 5–8, and widget pinning.
- A built-in replay harness, metrics logging, an ABAB experiment mode and data export.

**Non-goals**

- Icon packs, theming engines, folders, a desktop grid, gesture-customisation menus.
- Cloud sync, accounts, analytics SDKs, ads. The app makes no network calls at all.
- Tablet and foldable layouts (portrait phone only in v1).
- Shipping on the Play Store (side-loaded; your personal updater can distribute it).

## Tech stack and project setup

Use native Kotlin with Jetpack Compose, minSdk 29 and targetSdk set to the latest stable release, and the latest stable version of every library at the time you start.

| Concern | Choice | Notes |
| --- | --- | --- |
| Language | Kotlin, coroutines + Flow | No RxJava, no Java sources |
| UI | Jetpack Compose, Material 3 | Widgets via `AppWidgetHostView` inside `AndroidView` |
| DI | Hilt | One graph; engine and data layers injectable for tests |
| Storage | Room on SQLCipher for Android (`SupportOpenHelperFactory`) | Passphrase generated once, wrapped by an Android Keystore AES key |
| Settings | Jetpack DataStore (Proto) | Flags, thresholds, user tags, experiment state |
| Background work | WorkManager | Log backstop every 15 min; L4 training weekly while charging + idle |
| Context | Play services location: Activity Recognition Transition API, fused location (foreground, one-shot) | No geofences, no background location |
| L4 model | Pure-Kotlin logistic ranker with feature crosses, trained by SGD on-device | No ML runtime dependency; a TFLite swap is possible later behind the same interface |
| Testing | JUnit5, Turbine, Robolectric, Compose UI test, Macrobenchmark | Engine is pure Kotlin → fast JVM tests |
| Build | Gradle Kotlin DSL, version catalog, R8 full mode | `INTERNET` permission deliberately absent from the manifest |

**Gradle modules**

| Module | Responsibility |
| --- | --- |
| `:app` | `Application`, `HomeActivity` (the HOME intent filter), navigation, Hilt entry |
| `:core:data` | Room database, DAOs, encryption, export |
| `:core:context` | Event ingestion, context sampler, place clustering, activity transitions |
| `:engine` | Scorers L0–L4, blender, ranker, explanations. Pure Kotlin, no Android imports |
| `:feature:home` | Widget stack, prediction row, dock, search, app list |
| `:feature:onboarding` | Permission flow, cold-start seeding, focus tagging |
| `:feature:settings` | Settings, scorecard, experiment controls |
| `:eval` | Replay harness, metrics, ABAB scheduler. Also runnable as a JVM CLI on an exported database |

**Manifest essentials:** `HomeActivity` with `MAIN` + `HOME` + `DEFAULT` categories, `launchMode=singleTask`, `excludeFromRecents`. Permissions: `PACKAGE_USAGE_STATS`, `ACTIVITY_RECOGNITION`, `ACCESS_FINE_LOCATION`, `ACCESS_WIFI_STATE`, and a `<queries>` element for `MAIN`/`LAUNCHER` intents. A `NotificationListenerService` is declared but stays inactive until you grant notification access.

Widget binding needs no manifest permission: call `AppWidgetManager.bindAppWidgetIdIfAllowed()`, and if it returns false, launch `ACTION_APPWIDGET_BIND` so you can approve that widget.

## Architecture

&#91;embedded content: module architecture · 6 modules, one feedback loop\]

Data flows one way, from system signals through the encrypted log into the engine and onto the home screen. Your launches and corrections flow back into the log. `:feature:onboarding` and `:feature:settings` write to DataStore and aren't shown here.

## Data model

All persistent state lives in one encrypted Room database, `augur.db`. Raw tables are append-only. Count tables are derived from them and can be rebuilt from the raw tables at any time (`RebuildCountsUseCase`), so a scorer bug never corrupts history.

**Raw tables (append-only)**

| Entity | Fields | Indexes |
| --- | --- | --- |
| `UsageEvent` | `id`, `ts: Long`, `pkg: String`, `cls: String?`, `type: Int` (resumed, paused, screen interactive/non-interactive, keyguard hidden), `sessionId: Long` | `(ts)`, `(pkg, ts)` |
| `Launch` | `id`, `ts`, `pkg`, `shortcutId: String?`, `source: Enum` (PREDICTION\_ROW, DOCK, SEARCH, APP\_LIST, WIDGET, NOTIFICATION, OTHER), `slot: Int?`, `screenOnId`, `homeOriginated: Boolean` | `(ts)`, `(screenOnId)` |
| `ScreenOn` | `id`, `ts`, `unlockTs: Long?`, `homeShownTs`, `contextId`, `experimentArm: Enum?` | `(ts)` |
| `ContextSnapshot` | `id`, `ts`, `hourOfWeek: Int` (0–167), `isWeekend`, `placeId: Long?`, `motion: Enum` (STILL, WALKING, RUNNING, BICYCLE, VEHICLE, UNKNOWN), `headphones`, `charging`, `ringer`, `prevPkg: String?`, `modeId: Long?` | `(ts)` |
| `Shown` | `screenOnId`, `surface: Enum` (ROW, STACK, SEARCH\_ZERO), `rank`, `pkg`, `shortcutId?`, `widgetId?`, `score: Float`, `rungMask: Int`, `modelVersion` | `(screenOnId)` |
| `Feedback` | `id`, `ts`, `kind: Enum` (NOT\_NOW, NEVER\_HERE, PIN, WIDGET\_PIN, WIDGET\_SWIPE, WIDGET\_DWELL, WIDGET\_TAP), `pkg?`, `widgetId?`, `contextId` | `(ts)` |
| `NotificationEvent` | `id`, `ts`, `pkg`, `isConversation`, `senderKey: String?` (hashed) | `(pkg, ts)` |

**Derived and configuration tables**

| Entity | Fields | Purpose |
| --- | --- | --- |
| `AppCount` | `pkg`, `decayedCount: Double`, `lastTs` | L0 |
| `TransitionCount` | `prevPkg` (or `__UNLOCK__`), `nextPkg`, `count` | L1 |
| `FeatureCount` | `featureKey` (e.g. `how:41`, `place:3`, `motion:VEHICLE`), `pkg`, `count` | L2 |
| `BanditArm` | `pkg`, `contextBucket`, `alpha`, `beta` | L3 |
| `LinearModel` | `version`, `weights: Blob`, `trainedTs`, `replayTop4` | L4 |
| `Place` | `id`, `name?`, `bssids: List<String>`, `centroidLat/Lng?`, `radiusM`, `visitCount` | Place clusters |
| `Mode` | `id`, `name`, `signature` (hour-of-week × place × motion), `dockPkgs`, `widgetId?`, `confirmed` | Routines |
| `AppMeta` | `pkg`, `label`, `installedTs`, `pinnedSlot?`, `focusTagged`, `excludedPlaces: List<Long>` | User choices |
| `WidgetSlot` | `appWidgetId`, `provider`, `order`, `pinnedUntil?` | Stack contents |
| `ReplayResult` | `runTs`, `rung`, `top1`, `top4`, `mrr`, `nEvents`, `windowStart/End` | Flag decisions |

Hash anything that identifies a person (a notification sender) with SHA-256 plus a per-install salt before writing it. Message text is never read.

## Data collection

Collection piggybacks on the moments the launcher is already in the foreground. The only background work is a 15-minute backstop job and the Activity Recognition broadcast.

**Event ingestion (`EventIngestor`)**

1. Triggers: `HomeActivity.onResume`, plus a `PeriodicWorkRequest` every 15 minutes with no constraints.
2. Call `queryEvents(lastIngestedTs + 1, now)` and keep the types listed in `UsageEvent`. Insert in one transaction, then advance `lastIngestedTs` in DataStore only after the commit.
3. Session boundaries: `SCREEN_NON_INTERACTIVE` closes the current `sessionId`; the next `SCREEN_INTERACTIVE` opens a new one.
4. Count updates (L0–L2 tables) run in the same transaction as the insert, so counts and the raw log never disagree.
5. Gap detection: if the earliest event the system returns is more than 1 hour after `lastIngestedTs` while the device had screen-on time in between, insert a `GAP` marker and show a one-line warning card on home.

**Launch attribution**

- Every launch Augur performs writes a `Launch` row first (source, slot, `screenOnId`, `homeOriginated = true`), then starts the activity through `LauncherApps.startMainActivity()` or `startShortcut()`.
- A foreground app that Augur didn't launch is `NOTIFICATION` if the notification listener saw that package's notification removed with `REASON_CLICK` within 3 s, otherwise `OTHER`. Neither counts toward hit rate.

**Context sampling (`ContextSampler.snapshot()`), budget 30 ms on the main path**

| Signal | Source | Rule |
| --- | --- | --- |
| Hour-of-week | Clock | `dayOfWeek * 24 + hour`, local time zone |
| Place | Wi-Fi BSSID via `WifiManager`; fallback fused `getCurrentLocation(PRIORITY_BALANCED_POWER_ACCURACY)` | Use the cached place if under 10 min old. Otherwise resolve asynchronously; the result may refine the row once, only before the first touch and within 300 ms of display |
| Motion | Activity Recognition Transition API (enter/exit for all supported types), registered at boot and on app start | Latest transition stored in DataStore; never polled |
| Headphones | `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` | True for wired, Bluetooth A2DP or BLE audio |
| Charging | `BatteryManager.isCharging` | — |
| Previous app | Last `ACTIVITY_RESUMED` package in this session other than Augur | `null` right after unlock |
| Mode | `ModeDetector.match(snapshot)` | Confirmed modes only |

**Place clustering (`PlaceClusterer`)**

- Wi-Fi first: BSSIDs seen together on 2+ separate days merge into one `Place`.
- Location stays: fixes within 150 m spanning 10 minutes or more, on 2+ separate days, become a `Place` with a centroid and radius.
- New places are unnamed. A home card asks once to name a place after its 5th visit ("Home", "Office", or skip).

**Cold-start seeding (onboarding)**

- Call `queryUsageStats(INTERVAL_BEST, now - 30d, now)` and seed `AppCount.decayedCount` from total foreground time and last-used time, using the same half-life as L0.
- Seeding writes only to the derived tables, marked `seeded = true`, so replay can exclude it.

## Prediction engine

`:engine` is pure Kotlin. It takes a context snapshot and a candidate list and returns a ranked list with explanations. Apps, shortcuts and widgets share the same machinery; only the candidate set and the feedback events differ.

```kotlin
interface Scorer {
    val rung: Rung                      // L0..L4
    fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray   // log p(cand | ctx), normalised over cands
    fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>)
    fun explain(ctx: Ctx, cand: Cand): Reason?
}

data class Ranked(val cand: Cand, val p: Double, val reason: Reason?, val slot: Int)
```

**Candidates.** Every launchable activity from `LauncherApps.getActivityList()`, plus app shortcuts (`pkg/shortcutId`) you've launched through Augur 3 or more times. Excluded: Augur itself, and apps pinned to the dock (they're already one tap away).

**Rungs**

| Rung | Formula | Defaults |
| --- | --- | --- |
| L0 | `c ← c·2^(−Δt/H) + 1` on each launch. `logit = ln(c_now + 0.1) + β·e^(−age/τ)`, softmax over candidates | H = 7 d, β = 1.0, τ = 30 min |
| L1 | `p(next \| prev) = (n(prev,next) + α) / (n(prev) + α·\|A\|)`, with prev = `__UNLOCK__` at session start | α = 1 |
| L2 | Naive Bayes: `ln p(a) + Σ_f ln p(f \| a)`, where `p(f \| a) = (n(f,a) + 1) / (n(a) + \|V_f\|)`. Each launch also adds 0.5 to the neighbouring hour-of-week buckets (±1 h) | Features: hour-of-week, weekend, place, motion, headphones, charging, prev app |
| L3 | Thompson sampling for slot 4 only: for candidates ranked 4–12, draw `θ ~ Beta(α, β)` for (pkg, contextBucket) and show the max. Reward: launched from slot 4 within 30 s → α += 1, else β += 1 | contextBucket = 4-hour block × place; prior Beta(1, 1) |
| L4 | Logistic ranker over crosses (pkg×hour-block, pkg×place, pkg×motion, pkg×prev, pkg×headphones) plus the L0–L2 log-probs as features. Positives: launches. Negatives: shown-but-not-launched plus 10 random candidates | SGD, lr 0.05, L2 = 1e-4, 5 epochs over the last 8 weeks, weekly |

**Blending.** `score = Σ w_r · logProb_r` over enabled rungs. Defaults: w0 = 1.0, w1 = 0.5, w2 = 1.0, w4 = 1.0. The replay harness tunes the weights by grid search (step 0.25, range 0–2) to maximise top-4 hit rate on the latest held-out week. Softmax gives `p`.

**Ranker (`RowRanker`), run on screen-on and on return home only**

1. **Filter:** focus-tagged apps during focus hours; `NEVER_HERE` at the current place; `NOT_NOW` for this contextBucket for 2 h.
2. **Follow-on:** if `prev` is set and L1's best candidate has p ≥ 0.35, it takes slot 1.
3. **Confidence:** fill slots 1–3 only with candidates where p ≥ τ (τ = 0.05). Unfilled slots stay empty.
4. **Stickiness:** an app still in the top 8 keeps its slot from the previous row unless a challenger's score is more than 1.15× its own.
5. **Exploration:** if L3 is on, slot 4 comes from L3; otherwise it is rank 4 under the same confidence rule.
6. **Log:** write a `Shown` row for every slot and every ranked candidate down to rank 12 (needed for MRR and L4 negatives).

**Explanations.** L2's reason is the feature with the largest log-likelihood ratio, rendered from templates: "Weekdays 9–10 at Office · 14 of your last 20 opens". L1's reason: "Often opened after Maps". If several rungs give a reason, show the one with the largest blended contribution.

**Widgets.** Candidates are the widgets in the stack. Feedback weights: tap 1.0, pin 2.0, dwell ≥ 2 s with no launch 0.3, swipe-away −0.5. These feed L0/L2-style counts (fractional counts are allowed). A pinned widget overrides the ranking until `pinnedUntil`.

**Modes (`ModeDetector`, weekly).** Group screen-ons by (2-hour block × place × motion). A group becomes a proposed mode if it occurs at least 3 times a week for 3 weeks and its top-4 set is stable (Jaccard ≥ 0.6 week over week). When you confirm a mode, it can set its own dock and default widget.

**Feature flags (`FlagController`).** A rung is on only if the latest replay shows `top4(with rung) − top4(without) ≥ 2.0 points` with at least 300 held-out home-originated launches. Until there is enough data only L0 is on, and L1/L2 switch on as soon as they qualify. You can override any flag in Settings, and the override is logged.

**Performance budget.** Scoring + ranking for 300 candidates in under 8 ms on a mid-range device. Count tables are cached in memory, loaded at process start and written through on update.

## Home screen UI

One screen, four zones, no pages. Visual language: reuse the Northstar Geist design system (type scale, spacing, motion, haptics) so Augur matches the rest of your apps. Wallpaper shows through with a subtle scrim behind text.

**Layout, top to bottom (portrait)**

| Zone | Size | Contents | Behaviour |
| --- | --- | --- | --- |
| Mode chip | 32 dp row | Current confirmed mode ("Office") or nothing | Tap → context sheet |
| Widget stack | Full width, height of the current widget (max 220 dp) | One hosted widget at a time; dots show stack position | Horizontal swipe = next widget; long-press = Pin 1 h / Remove / Add widget / Why this? |
| Cards | 0–1 card, 72 dp | Gap warning, place-naming prompt, mode proposal, weekly scorecard (Sunday evening) | Swipe away to dismiss; never more than one at a time |
| Prediction row | 4 slots, 56 dp icons + 12 sp label | Apps or shortcuts (badge with the app icon) | Tap = launch; long-press = action sheet; horizontal swipe = ranks 5–8 |
| Dock | 5 slots, 56 dp icons, no labels | Pinned apps | Never changes automatically; long-press = Unpin / Replace |
| Search bar | 48 dp pill, bottom | Placeholder text "Search" | Tap or swipe up anywhere → search with the keyboard open |

**Prediction-row action sheet (long-press):** "Why this?" (one line), Not now, Never here, Pin to dock, App info. Each action writes a `Feedback` row and applies immediately.

**Search screen**

- Empty query: ranks 1–8 as a grid, then the full A–Z list below (this is the only app list).
- Typed query: match order is label prefix > word-start > subsequence (fuzzy); ties are broken by blended `p`. Results include shortcuts. Enter launches the top result.
- Back, the home button or a swipe down closes search.

**Gestures on empty home space**

- Swipe down: expand notifications (`StatusBarManager` via reflection with `EXPAND_STATUS_BAR`; if that's unavailable, do nothing).
- Long-press: context sheet (place, hour block, motion, mode, rungs on) plus links to Settings and Scorecard.

**States**

| State | What shows |
| --- | --- |
| First run | Row from seeded L0; a card explains that suggestions improve over the first week |
| Low confidence | Fewer than 4 icons in the row; empty slots stay empty |
| Permission missing | A card naming the missing permission and the feature it disables; tap opens the right settings screen |
| Focus hours | Focus-tagged apps hidden from row and zero-query search; a small focus glyph on the mode chip |

**Motion and feel**

- The row never changes while visible. On return home, changed slots cross-fade over 150 ms; unchanged slots don't animate.
- Haptics: `LONG_PRESS` on sheets, `CONFIRM` on corrections.
- Cold start to first frame under 300 ms; returning home to an updated row under 16 ms after `onResume`.
- Accessibility: every icon has a content description, touch targets are at least 48 dp, and TalkBack reads stack → row → dock → search.

## Onboarding, permissions and settings

Onboarding is 6 screens, each asking for one thing with one sentence explaining why. Required permissions block progress; optional ones can be skipped.

1. **Welcome:** what Augur does, and that nothing leaves the phone.
2. **Usage access** (required): opens `Settings.ACTION_USAGE_ACCESS_SETTINGS`. Without it there are no predictions.
3. **Activity recognition + location** (required): runtime prompts. "Location is read only while the home screen is visible."
4. **Notification access** (optional): opens `ACTION_NOTIFICATION_LISTENER_SETTINGS`. If skipped, the notification boost and NOTIFICATION launch attribution stay off.
5. **Set up home:** pick up to 5 dock apps (pre-filled from seeded L0 top 5), tag distracting apps, set focus hours (default: weekdays 09:00–13:00).
6. **Make default:** `RoleManager.createRequestRoleIntent(ROLE_HOME)`.

After step 6, run cold-start seeding and the first ingestion, then open home.

**Settings**

| Group | Items |
| --- | --- |
| Home | Dock apps; widget stack (add, reorder, remove); row size fixed at 4 |
| Focus | Tagged apps; focus hours per weekday |
| Places and modes | Rename or delete places; confirm, rename or delete modes; per-mode dock and widget |
| Intelligence | Per-rung status (on/off, last replay result, why); manual override per rung; thresholds (τ, stickiness margin, half-life) under an "Advanced" fold |
| Experiment | Start/stop ABAB; current arm; results so far |
| Data | Export database (decrypted copy, via the share sheet); erase all learning; event-log retention (default: keep forever) |
| Permissions | Status of each, with a deep link to fix |

## Evaluation tooling

The app measures itself: the same code that ranks on the phone is replayed against history, and its results switch features on and off.

**Replay harness (`:eval`)**

- Input: the raw tables from a time window. It runs on the phone as a weekly WorkManager job (charging + idle), and as a JVM CLI against an exported database: `./gradlew :eval:run --args="--db augur.db --holdout 7d"`.
- Procedure: reset all derived tables in memory. Stream events in time order. At each home-originated launch in the held-out window, snapshot the context as it was, rank all candidates with the configuration under test, record the launched candidate's rank, then apply the launch as an update. Seeded counts are excluded.
- Configurations per run: L0 alone, L0+L1, L0+L1+L2, +L3 (simulated; reward only when the launched app equals the slot-4 pick), +L4, plus two references: pure most-recent and pure most-frequent. Also the blend-weight grid search.
- Output: a `ReplayResult` row per configuration (top-1, top-4, MRR, n). `FlagController` then applies the +2-point rule.

**Live metrics (computed daily from the raw tables)**

- Top-4 hit rate: `Launch` rows with `homeOriginated` and `source = PREDICTION_ROW`, divided by all home-originated launches.
- Unlock-to-app time: `KEYGUARD_HIDDEN` → the target's `ACTIVITY_RESUMED` in the same session, home-originated launches only. Report the median and p75.
- Search/drawer share, slot churn per screen-on, correction rate.

**ABAB experiment mode**

- 4 consecutive weeks, starting Monday 00:00. Arm A = L0 with stickiness; arm B = the configuration `FlagController` enabled. Each `ScreenOn` is stamped with its arm.
- At the end, the Experiment screen shows the per-week metrics, and passes only if B beats A in every B week on median unlock-to-app time and search/drawer share.

**Battery check (manual, once per release)**

- Run `adb bugreport` after a normal day and load it into Battery Historian. Pass: no wakelocks held by Augur, no location requests while home isn't visible, jobs limited to the 15-minute backstop and charging-time training.

## Testing and acceptance criteria

A feature is done when its tests pass and its acceptance line below holds on a real device.

**Automated tests**

- **Engine (JVM, JUnit5):** each scorer on hand-built event sequences with known answers. For example, after 10 launches of A at 09:00 on weekdays, L2 ranks A first at 09:00 Tuesday. Further cases: Markov smoothing sums to 1; the stickiness margin is respected; filters remove focus-tagged and `NEVER_HERE` apps; the confidence threshold leaves slots empty.
- **Replay determinism:** the same database and configuration give byte-identical `ReplayResult`s (L3 uses a seeded RNG in replay).
- **Leakage test:** replay results must not change when every event after the evaluation point is deleted. This proves the harness never uses future data.
- **Data layer (Robolectric):** ingestion is idempotent (running twice inserts nothing new); counts rebuilt from raw tables equal the live counts; gap detection fires on a synthetic gap; the encrypted database can't be opened without the key.
- **UI (Compose UI test):** the row doesn't recompose while visible after a ranker update; the action sheet writes the right `Feedback`; search ranking order for prefix, word-start and fuzzy matches.
- **Performance (Macrobenchmark):** cold start under 300 ms, return-home frame under 16 ms, ranker under 8 ms for 300 candidates.

**Acceptance (on device)**

- [ ] Augur can be set as default home; home, back and recents behave like a stock launcher.
- [ ] All 6 onboarding steps work, and a denied required permission shows the right card.
- [ ] Widgets bind, configure, resize to the stack width and survive reboot.
- [ ] 7 days of continuous logging with zero `GAP` markers.
- [ ] Replay runs on the phone and via the CLI and produces matching numbers.
- [ ] `FlagController` turns rungs on only per the +2-point rule.
- [ ] Battery Historian check passes.
- [ ] ABAB mode completes 4 weeks and reports pass or fail.

## Design phase

No UI code gets written until you've approved high-fidelity screens and flow sheets. The only work allowed alongside design is the M1 logger, which has no user-facing UI and needs calendar time to collect data.

**Deliverables**

1. **Design tokens:** colour, type scale, spacing, corner radii, motion durations and haptic map, based on the Northstar Geist system, in light and dark. These are exported as a Compose theme file so implementation uses them directly.
2. **High-fidelity screens** at phone size (portrait, 412 × 915 dp), light and dark:

| Screen | States to show |
| --- | --- |
| Home | Weekday morning at home, at the office, commuting (vehicle + headphones), late night, focus hours |
| Home edge cases | First run (seeded), low confidence (2 icons), permission-missing card, gap warning card |
| Prediction action sheet | "Why this?" line, Not now, Never here, Pin to dock, App info |
| Search | Zero query (top 8 + A–Z list), typed prefix match, fuzzy match, shortcut result |
| Widget stack | Stack dots, long-press menu, add-widget picker, pinned state |
| Cards | Place naming, mode proposal, weekly scorecard |
| Context sheet | Place, hour block, motion, mode, active rungs |
| Onboarding | All 6 steps, including a denied-permission state |
| Settings | Intelligence (rung status + reasons), Experiment, Data, Focus |

3. **Flow sheets:** each key flow laid out as a left-to-right sequence of screens, with the gesture or tap marked on every step:
   - Open a predicted app
   - Search to a non-predicted app
   - Correct a wrong prediction (Not now → the next return home)
   - Pin a widget
   - Context change across a day (morning at home → office → commute → night)
   - Full onboarding run
4. **Interaction notes** on the screens: gesture map, timings (changed slots cross-fade over 150 ms; nothing moves while visible), haptics, empty and error states.

**Approval gate (before M2 starts)**

View the screens full screen on your phone at actual size, and walk through each flow sheet. For every task below you should be able to point to the exact tap or gesture:

- Open a predicted app from the row in 1 tap.
- Find any non-predicted app through search in 3 taps or fewer (including typing).
- Correct a wrong prediction with "Not now".
- Pin a widget for an hour.
- Explain, from the "Why this?" line alone, why an app was suggested.
- Reach every primary control (row, dock, search) one-handed: all within the bottom two-thirds of the screen.

Pass: every task is obvious from the sheets, every state in the table is designed, and you've signed off on the tokens. Fail: any task needs explaining, or a state is missing. Fix the design and review again before writing UI code.

## Build order

Design comes first (M0), and the logger is built alongside it because it has no UI and real data takes weeks to collect. No UI code starts until M0 is approved. Each milestone ends with an exit check; don't start the next until it passes.

1. **M0 — Design.** Tokens, high-fidelity screens, flow sheets and interaction notes, as set out in the Design phase section.
   - Exit: the approval gate passes and you've signed off.
2. **M1 — Logger (runs in parallel with M0).** `:core:data` (encrypted Room, all raw tables), `EventIngestor`, `ContextSampler`, `PlaceClusterer`, a debug screen listing today's events. Ship it as a plain app (not yet a home app).
   - Exit: 7 days, zero gaps, every launch you make appears with the right context.
3. **M2 — Shell.** Starts only after M0 approval. `HomeActivity` as the default home, dock, search with the A–Z list, widget stack hosting, onboarding, launch attribution, built with the M0 tokens.
   - Exit: usable as a daily launcher with no prediction; acceptance items 1–3 pass; screens match the approved designs side by side.
4. **M3 — Engine L0–L2 + replay.** Scorers, blender, `RowRanker`, explanations, corrections, `:eval` harness and CLI, `FlagController`.
   - Exit: replay on your M1 data reports results for every configuration; the leakage and determinism tests pass.
5. **M4 — Prediction surfaces.** Prediction row, follow-on, shortcuts, the widget ranking, focus guardrails, cards, cold-start seeding.
   - Exit: performance budgets met; the row never changes while visible; every designed state is reachable on device.
6. **M5 — L3, L4, modes, notification boost.** Bandit slot, logistic ranker with weekly training, `ModeDetector`, notification listener.
   - Exit: each is on or off per its replay result, with the reason visible in Settings.
7. **M6 — Prove it.** Scorecard, ABAB mode, battery check.
   - Exit: all acceptance items ticked. If ABAB fails, the kill criterion in the design doc applies.
