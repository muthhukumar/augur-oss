# Context-Aware Android Launcher — Design Doc

Nov 27, 2026 · @Muthu

This launcher wins only if it puts the app you want in front of you faster than a plain "most-used" list does. Every design choice below is judged by two numbers: **top-4 hit rate** (was your next app among the 4 shown?) and **median unlock-to-app time**.

The home screen is widget-first, with no app grid: one context-aware widget stack, one prediction row, a fixed dock and a search bar. All learning stays on the device. Prediction is built as a ladder from the simplest model upward, and a rung ships only if it beats the rung below it on your own replayed usage log.

## Success metrics

Two primary metrics decide everything; three guard metrics stop the primary ones from being gamed. Only launches the launcher could have served count: an app opened from a notification, from Recents or by a link isn't a launcher miss.

| Metric | Definition | Measured from | Role |
| --- | --- | --- | --- |
| Top-4 hit rate | Home-originated launches whose target was in the 4 shown predictions ÷ all home-originated launches | Launcher's own launch log | Primary |
| Unlock-to-app time (median) | Time from `KEYGUARD_HIDDEN` to the target app's `ACTIVITY_RESUMED`, home-originated launches only | `UsageEvents` | Primary |
| MRR | Mean of 1 ÷ rank of the actual app in the full ranked list (0 if absent) | Offline replay | Model comparison |
| Slot churn | Prediction slots that changed app per screen-on | Launcher log | Guard: stability, muscle memory |
| Search/drawer share | Launches via search or the full app list ÷ home-originated launches | Launcher log | Guard: should fall as hit rate rises |
| Background energy | Launcher's wakeups, jobs and location requests per day | Battery Historian, `dumpsys batterystats` | Guard: negligible, no held wakelocks |

A "home-originated launch" is a foreground event whose previous foreground app was the launcher itself. Log this tag at launch time; don't rebuild it later.

## Raw material

The design starts from 2–4 weeks of your own event log, not from guesses about your habits. Build a tiny "logger" app first and let it run before you design any UI.

| Source | What it gives | Notes |
| --- | --- | --- |
| `UsageStatsManager.queryEvents()` | Every foreground/background transition with a timestamp (`ACTIVITY_RESUMED`, `ACTIVITY_PAUSED`, `SCREEN_INTERACTIVE`, `KEYGUARD_HIDDEN`) | Needs the Usage Access special permission. The system keeps event-level history only for a short window (days), so copy it into Room every few hours from day one |
| `UsageStatsManager.queryUsageStats()` | Daily or weekly per-app totals kept much longer | For cold start: seed frequency priors on install so day one isn't empty |
| Activity Recognition Transition API | Still / walking / in vehicle / on bicycle transitions | `ACTIVITY_RECOGNITION` permission. Low power because it's batched by Play services |
| Place signal | Connected Wi-Fi BSSID, or coarse location sampled when the home screen appears | The launcher is in the foreground whenever it's visible, so it can read context at that moment and avoid background location entirely |
| Device state | Headphones/Bluetooth connected, charging, ringer mode, screen-on reason | Sticky broadcasts and `AudioManager`: cheap and strongly predictive (headphones → music/podcast) |
| `LauncherApps` | Installed activities, package changes, app shortcuts (`getShortcuts`) | Shortcut access needs you to be the default home app. Declare a `<queries>` MAIN/LAUNCHER filter for Android 11+ package visibility |
| AOSP Launcher3 source | How a real launcher does `AppWidgetHost`, widget binding/config, workspace model, prediction row | Read `AppWidgetHost` usage and the all-apps prediction code before writing your own |
| `android.app.prediction.AppPredictor` | Pixel launcher's system prediction service | System API only: a third-party launcher can't call it, so the predictor is yours to build |
| LSApp dataset (Aliannejadi et al.) | Multi-user app-usage sessions with timestamps | Sanity-check that your model generalises beyond you |
| Frappe dataset (Baltrunas et al.) | App usage with context (time, weekday, location type) | Context-aware recommendation benchmark |

**Logger schema (Room):** `event(ts, package, type, launchedFrom, screenOnId)`, `context(screenOnId, ts, hourOfWeek, placeId, motion, headphones, charging)`, `shown(screenOnId, slot, package, score, modelVersion)`. The `shown` table records exactly what was predicted each time; without it you can't compute a hit rate later.

The dataset names and authors above are from memory and weren't checked online for this draft. Confirm them before relying on them.

## Prediction ladder

Climb one rung at a time. A rung earns its place only if offline replay shows at least +2 points top-4 over the rung below; otherwise the simpler rung ships. Every rung is a scorer `score(app | context)`, so they plug into the same ranker and can be blended.

| Rung | Model | Captures | On-device cost |
| --- | --- | --- | --- |
| L0 — baseline | Exponentially decayed launch count (half-life \~7 days) + a recency bonus | "What I use a lot, lately" | Counter update per launch; nothing scheduled |
| L1 — sequence | First-order Markov: P(next app \| previous app), with an "unlock" start state, add-one smoothing | Chains (maps → ride app, camera → gallery) | One count table in Room |
| L2 — context | Naive Bayes over hour-of-week bucket, weekday/weekend, place, motion, headphones, charging, previous app | Routines tied to time and place | Count tables; scoring 100 apps is well under a millisecond |
| L3 — exploration | Contextual bandit (Thompson sampling) on slot 4 only; reward = launched from the slot within 30 s | Stops the row going stale; tests new apps without hurting slots 1–3 | Beta parameters per app × context bucket |
| L4 — learned ranker | Gradient-boosted trees or a small TFLite model on the same features, trained on-device weekly | Feature interactions the counts miss | A weekly WorkManager job while charging and idle |

**Pipeline.** Event sources write to the Room log. A feature extractor turns each screen-on into a context vector. Rung scorers are blended into one ranked list, and the ranker applies stickiness and a confidence threshold (see Interaction model). The home UI shows the result and logs what was shown and what you launched, which feeds the counts back. Count updates happen inline on each launch. The only scheduled work is the event-log copy (a few times a day) and, if L4 ships, a weekly retrain while charging.

&#91;embedded content: prediction pipeline · 6 stages, one feedback loop\]

The ranker runs only when the screen turns on or you return home; what you actually launch is logged against what was shown.

**Battery cost.** L0–L3 are arithmetic on tables already in memory, triggered by events you'd receive anyway. L4 is the only rung with a real cost, and it's confined to charging + idle windows. Location is read only when the home screen appears, never on a background schedule.

**Features worth getting right:** hour encoded as hour-of-week (168 buckets, with neighbouring buckets smoothed) rather than raw hour; place as clusters of Wi-Fi BSSIDs or stay points, named by you (Home, Office) rather than coordinates; a "session" defined as screen-on → screen-off, so the previous-app feature resets correctly.

## Interaction model

Most of the screen never moves; intelligence lives in two marked zones. Research on adaptive menus (Findlater & McGrenere 2004) found that layouts which rearrange themselves slow people down. Gajos et al. (2006) found "split" interfaces work best: predictions are *copies* shown in a separate area, while every app keeps its fixed home.

**Screen layout, top to bottom**

1. **Context widget stack** (adaptive zone 1): one widget slot that shows the widget most likely to be useful now (calendar on weekday mornings, media controls when headphones connect). Swipe to see the next ones.
2. **Prediction row** (adaptive zone 2): 4 apps, visually distinct from the dock (lighter treatment and a small "suggested" marker).
3. **Dock**: 4–5 apps you pin. They never change automatically.
4. **Search bar**: swipe up anywhere opens it with the keyboard already up. Results are ranked by the same model.

**Rules that protect muscle memory**

- Predictions update only when the screen turns on or you return home, never while the screen is visible. Nothing shifts under your finger.
- Sticky slots: an app that is still predicted keeps its slot. A new app displaces one only if its score beats the incumbent by a margin (start at 15%, tune using slot churn).
- Apps predicted with high confidence fill slots from the left; slot 4 is the exploration slot.
- Confidence threshold: if the top score is weak, show fewer predictions (or your pinned favourites). An empty slot is better than noise.

**When a prediction is wrong**

- **Fast fallback:** search is one swipe away from anywhere. A miss should cost one gesture, never a hunt.
- **"Why this?"** Long-press a predicted app for a one-line reason built from the counts, e.g. "Weekdays 9–10 at Office · 14 of your last 20 opens". This is cheap with naive Bayes counts and it builds trust.
- **One-tap correction** from the same menu: *Not now* (a negative signal for this context), *Never here* (hard exclusion for this place), *Pin to dock*. Each writes to the log and adjusts the counts immediately.
- **Implicit negatives:** predicted apps you skip in favour of search are a weak negative signal, not a strong one. You may just have wanted something else.

## Features, interaction patterns and automations

Each feature names the metric it should move and the data it needs. Anything that moves neither primary metric is cut or kept behind a setting. Build in the order listed: the first four are the product, the rest are earned by data.

| # | Feature | What it does | Moves | Needs |
| --- | --- | --- | --- | --- |
| 1 | Unlock prediction row | 4 apps ranked for this moment, sticky slots, confidence threshold | Top-4 hit rate, unlock-to-app time | Event log, context vector, L0–L2 |
| 2 | Follow-on suggestions | When you come home from app X, the row leads with what you usually open after X (maps → ride app, camera → gallery) | Top-4 hit rate within a session | L1 Markov table |
| 3 | Context widget stack | Shows the widget most likely to be used now; learns from widget taps the same way apps are learned from launches | Time-to-information; widget tap rate | `AppWidgetHost`, widget-interaction log, headphones/time/place |
| 4 | Predictive search | Zero-query shows the next 8 predictions; typed results ranked by context, not alphabetically; fuzzy matching | Keystrokes to target; search/drawer share | Same ranker; installed-app index |
| 5 | Deep-action predictions | Predicts app *shortcuts*, not just apps ("Message Amma", "Navigate home"), from shortcuts you've launched via the launcher | Unlock-to-task time (skips in-app navigation) | `LauncherApps.getShortcuts()`, shortcut launch log |
| 6 | Detected routines ("modes") | Spots repeating context clusters (weekday commute, office hours, late night) and offers to name them; each mode can pin its own dock and widget | Hit rate at mode boundaries; fewer manual edits | Clustering on hour-of-week × place × motion |
| 7 | Arrival / departure moments | Changing place or motion (entering a vehicle, reaching Office) recomputes the row before you unlock | Top-4 hit rate right after a context change | Activity Recognition transitions, place clusters |
| 8 | Focus guardrails | Apps you tag as distracting are never predicted during hours you choose and need a deliberate search to open | Deliberately lowers hit rate for tagged apps; track tagged-app minutes | User tags, schedule |
| 9 | Cold-start seeding | On install, seeds L0 from `queryUsageStats` daily history so day one already beats an empty row | Day-1 hit rate | `queryUsageStats` |
| 10 | Honest scorecard | A small weekly card: "Predictions had your app 7 times in 10 this week", with a link to corrections | Trust; correction rate | `shown` + launch log |

**Interaction patterns**

- **Swipe the prediction row** sideways to reveal ranks 5–8. This is cheaper than search for near-misses.
- **Long-press on empty space** opens a "why this layout" sheet listing the active context (place, time bucket, mode). It makes the system transparent and easy to debug.
- **Pull down on the widget stack** to pin the current widget for an hour, overriding the model. Log the override as feedback.

**Optional, permission-heavy (decide later)**

- **Notification-aware boost:** with notification access, briefly boost an app that just got a notification from someone you message often. It could raise hit rate, but it needs a sensitive permission. Prototype only if replay shows that notifications precede home-originated launches often enough to matter.

## Verification plan

Three checks, none of which rely on your impression or mine. The intelligence ships only if all three pass.

**1. Offline replay (before any UI exists)**

1. Take 3–4 weeks of logger data. Hold out the final 7 days.
2. Walk the held-out week in time order. At each home-originated launch, train on everything strictly before it, rank all apps for that moment's context, and record the actual app's rank.
3. Report top-1, top-4 and MRR for L0, L1, L2 (and L3/L4 if built), plus two naive references: pure most-recent and pure most-frequent.
4. Repeat on LSApp to check the ranking generalises beyond you.

**2. Live A/B (alternating weeks, ABAB over 4 weeks)**

- A = baseline row (L0 with sticky slots); B = best rung from replay. Alternating cancels week-to-week drift.
- Compare median unlock-to-app time, top-4 hit rate, search/drawer share and slot churn.

**3. Battery**

- Capture a bug report on a typical day and load it into Battery Historian. Inspect the launcher's wakeups, jobs, location requests and wakelocks.

| Check | Pass | Fail |
| --- | --- | --- |
| Replay: best rung vs L0 | ≥ +10 points top-4 | Within noise of L0 |
| Replay: each rung vs the one below | ≥ +2 points top-4 | Less → drop that rung |
| Live A/B: unlock-to-app time | Median lower in every B week | Equal or higher in any B week |
| Live A/B: search/drawer share | Lower under B | Higher under B |
| Live A/B: slot churn | Under \~1 changed slot per screen-on | Rows feel jumpy; churn above that |
| Battery Historian | No held wakelocks; no scheduled location; jobs only for log copy and charging-time training | Launcher appears among top background drains |

**Kill criterion.** If after 4 weeks no rung beats L0 by the +10-point bar, the "intelligence" isn't worth its complexity. Ship L0 with sticky slots, the widget stack and fast search, and keep the logger running to retry with more data. The +10, +2 and churn thresholds are starting bars to adjust once you see your own numbers.

## Decisions

Every open question now has a default. "No compromises" here means build the full design, but let evidence decide what stays switched on, not convenience.

| Question | Decision | Why |
| --- | --- | --- |
| Is one person's data enough for L4? | Build the whole ladder, L0–L4, in v1. Each rung stays behind a flag that the offline replay turns on only if it clears its +2-point bar | Nothing is cut up front; nothing unproven reaches the home screen |
| Short event retention | Copy new events incrementally every time the home screen appears, plus a 15-minute periodic WorkManager job as a backstop. Detect gaps (no events across a known screen-on) and show a warning card | The launcher is foregrounded dozens of times a day, so copies are nearly free and the log is effectively lossless |
| Permissions | Required at onboarding: Usage Access, Activity Recognition, foreground location (for Wi-Fi BSSID/place). Per widget: bind prompt. Opt-in at onboarding, on if granted: notification access | Each required permission feeds a primary metric; notification access is offered from day one so the boost can be measured, not guessed |
| Where the log lives | On the device only, in Room, encrypted with a Keystore-backed key. Manual export to a file for your own analysis. No cloud sync | It's the most sensitive data the phone has; the predictor never needs a server |
| Distraction vs accuracy | Focus guardrails (feature 8) ship in v1, with distracting apps tagged during onboarding | "Distraction-free" is part of the goal, not an add-on |
| UI toolkit and platform | Kotlin + Jetpack Compose for the whole shell; widgets via `AppWidgetHostView` wrapped in `AndroidView`. minSdk 29 (Android 10), targetSdk = latest stable | API 29 brings the `ACTIVITY_RESUMED` event and the runtime Activity Recognition permission the design relies on |
| Widget learning signal | Tap = 1.0, explicit pin/override = 2.0, dwell (stack on screen ≥ 2 s with no launch) = 0.3, swiped away = −0.5 | Widgets are read more than tapped; dwell captures reading without letting it swamp real taps |

Remaining risk: these weights and thresholds are starting values. Tune them from the replay, not by feel.
