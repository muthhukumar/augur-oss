# Next: make Augur a complete launcher, and one no other launcher can be

Written 28 Nov 2026. Rewritten the same day: the first version only restated the user's feedback. This version has three parts:

1. **What the user asked for**, with the open decisions now made.
2. **Ideas only Augur can do.** The user approved seven of the twelve proposed; the rest are parked.
3. **What changes or is cut** from the request (agreed by the user).

This extends the spec. The user asked for these features, which overrides the spec's "no features beyond the spec" rule and two spec lines: "row size fixed at 4" and "Widget stack: one hosted widget at a time". Record every spec change in PROGRESS.md → Decisions as a user-approved amendment. The seven part 2 ideas are user-approved amendments too.

## Why part 2 exists

Every launcher has edit mode, a widget grid, wallpapers and hidden apps, and that's part 1. Augur is the only launcher that already has these:

- a per-screen-on context log: hour-of-week, place, motion, headphones, charging, ringer, previous app;
- notification senders, hashed;
- a ranker that turns any candidate into a calibrated probability in under 8 ms;
- a replay harness that can prove whether a change helps.

A feature belongs in part 2 only if it uses that engine and can be checked against a metric. "Looks nice" doesn't qualify.

---

## Part 1: what the user asked for

These requirements are unchanged from the user's feedback. Where the first version said "propose" or "pick", the choice is now made, with the reason.

### 1. Home layout is mine to arrange
- **Edit mode.** Long-press empty space → "Edit home" (the context sheet stays reachable from the same menu). In edit mode, every zone can be moved, resized, hidden and reordered by drag, with live preview, snapping, haptics, and Done/Cancel.
- **Search bar:** bottom (default), top or hidden. Swipe-up still opens search.
- **Dock:**
  - can be turned off;
  - 0–7 slots;
  - optional labels;
  - drag to reorder;
  - drop an app onto it from search or the row;
  - long-press → Remove / Replace.
- **Prediction row:**
  - 0–6 slots;
  - 1 or 2 lines;
  - labels on or off;
  - the swipe to the next ranks keeps working.

  The metric becomes "top-N in the visible row". **Decision:** stamp `rowSize` on every `ScreenOn` and lock the row size while an ABAB experiment runs. Stamping alone would let A and B weeks differ in N, and those weeks wouldn't compare.
- **Icon size and density:** S/M/L, applied everywhere.
- Every setting also lives in **Settings → Home**.

### 2. A real widget system
- **A cell grid sized from the screen width**, 4 columns on phones under 400 dp and 5 otherwise. Several widgets show at once.
- **Real sizes:**
  - A 1×1 takes one cell.
  - Resize handles respect `minWidth/minHeight`, `minResize*`, `maxResize*`, `resizeMode` and `targetCell*`.
  - Call `updateAppWidgetSize` with real size options.
- **Picker:** every provider, with previews, searchable, grouped by app, with size chips. Drag from the picker onto the grid.
- **Smart stack:** an option for any cell group, rotated by the existing widget ranking.
  - The swipe follows the finger 1:1, rubber-bands at the ends and settles with a spring.
  - Both neighbours stay composed and laid out during the drag, so no blank frame appears. That is the likely cause of today's "looks awful" transition: the next widget is inflated only once the swipe commits.
  - Check it frame by frame with `screenrecord`.
- **Long-press menu** opens under the finger, with Pin, Remove and "Why this?".
- **Persistence:** the layout survives reboot and app updates. A widget whose provider has disappeared becomes a dashed "App removed" cell with Remove.

### 3. Built-in actions ("tiles"), predicted like apps
**Decision: the tile set**

- **Flashlight:** `setTorchMode`, shows its state.
- **Lock screen:** `AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN`, so biometric unlock keeps working. Also double-tap empty space to lock (on by default once the service is enabled), and Lock in the long-press menu.
- **Do Not Disturb:** needs `ACCESS_NOTIFICATION_POLICY`.
- **Timer and alarm quick start:** `AlarmClock` intents.
- **Now playing:** `MediaSessionManager.getActiveSessions` through the existing notification listener.
- **Next calendar event:** optional `READ_CALENDAR`.
- **Connectivity:** Wi-Fi, Bluetooth and Internet `Settings.Panel`s.
- **Rotation lock and brightness:** one optional `WRITE_SETTINGS` grant covers both.

**Left out, with reasons:**

- **Battery tile:** the status bar already shows it.
- **Screenshot tile:** the system has one in every shade.
- **Calculator tile:** inline answers in search are faster (part 1, §5).
- **Quick note:** a note store is a second app. Use a "Capture" tile that sends `ACTION_SEND` to a note or task app the user picks.

**Decision: where predicted tiles show.** Tiles go in a separate **actions strip** of up to 2 chips above the row, shown only when a tile's probability clears τ. They don't go into the row:

- Mixing them in would make tiles compete with apps for row slots.
- It would also break "top-N hit rate" as an app metric.
- The strip gets its own hit rate.

Logging:

- Tile uses are logged as `LaunchSource.TILE`, with candidate key `tile/<id>`, plus `Shown` and `Feedback`.
- They're ranked by L0–L2 and gated by replay like any rung.
- "Why this?" works on them.

### 4. Wallpaper
- **Set the wallpaper:** the system picker, or a gallery image with crop and position, for home, lock or both.
- **Legibility:** pick the light or dark foreground from `WallpaperColors` hints, plus an adaptive scrim behind the row and dock.
- **Dynamic wallpaper:** see idea 7 (rhythm wallpaper). It replaces the generic dawn/day/dusk set.

### 5. Launcher basics
- Hide apps from search and A–Z.
- App shortcuts on long-press everywhere.
- Rename labels.
- Notification dots.
- Choose what swipe-down does: notifications or search.
- Back up and restore the layout to a file.
- Uninstall.
- Haptics and motion everywhere.

**Added:**
- **Inline search answers, all on the device:** arithmetic and unit conversion, settings deep links (typing "bluetooth" opens the panel), tiles, and contacts (optional `READ_CONTACTS`).
- **Settings → Apps → "Not opened in 60 days"** (from `queryUsageStats`), with one-tap uninstall.
- **New installs** get an exploration slot for 3 days through the existing bandit, so a new app doesn't stay invisible.

---

## Part 2: ideas only Augur can do (approved 28 Nov 2026)

The user approved these seven on 28 Nov 2026. They are in scope, built in this order after part 1's tiles step. For each idea:

- **Data** says whether Augur logs the signal today.
- **Metric** says which number should move.
- **Check** says how we'd know it worked.

### 1. Clipboard intent chip
You copy an address in a chat, go home, and the row's left slot says "Open in Maps". The same works for a phone number (Call or WhatsApp), a URL (Open), a tracking number or an OTP.

- **How:**
  - Home has window focus when visible, so it may look at the clipboard.
  - `ClipDescription.getConfidenceScore(TextClassifier.TYPE_ADDRESS / TYPE_PHONE / TYPE_URL …)` gives the clip's *type* without reading its text, so Android doesn't show the "pasted from your clipboard" toast. Verify this on the device.
  - The text is read only when you tap the chip.
  - The chip shows once per clip (`ClipDescription.getTimestamp`).
- **Learning:**
  - Log only the clip type and its age as a new L2 feature, never the text.
  - The engine then learns which app *you* take each type to: Uber vs Maps for an address, WhatsApp vs Dialer for a number.
- **Metric:** unlock-to-task time; row hit rate on sessions that start with a fresh clip.
- **Check:** replay with the clip-type feature on vs off.

### 2. Bounce detection
Sometimes you tap a predicted app and come straight back (resumed, then paused within about 2.5 s with no input). That's a mis-tap or a wrong prediction, and it's the clearest negative signal a launcher can get. Augur ignores it today.

- **How:** `UsageEvents` already has the timestamps.
  - A bounce writes a `Feedback(BOUNCE)` and counts as a strong NOT_NOW for that context.
  - On that return home, rank 2 takes the slot, and the row is still frozen while visible.
- **New guard metric:** bounce rate per slot. A high bounce rate on slot 1 means the confidence threshold τ is too low.
- **Data:** logged today; only the rule is new. This is the cheapest idea here.

### 3. People, not just apps
Predict "Amma · WhatsApp" on Sunday nights, not just "WhatsApp".

- **How:**
  - `LauncherApps` cached conversation shortcuts (`FLAG_MATCH_CACHED`) give a stable id per person per app.
  - The listener already stores a salted hash of each conversation's sender.
  - The engine already supports `pkg/shortcutId` candidates (M4), so a person becomes another candidate.
  - A person whose message arrived in the last few minutes gets the existing NB boost.
- **Shown as:** a contact-photo icon with the app badge, in the row, or as a "People" line in zero-query search.
- **Metric:** unlock-to-task time. It skips the in-app chat list, often 2–3 taps.

### 4. Ongoing pill
Navigation, a ride on its way, a food order, a running timer, a call on hold, media playing: these show as one pill above the row, and a tap goes straight back. Returning to a task in progress is the most predictable launch there is, and Augur scores it as a guess today.

- **How:**
  - `NotificationClicks.kt` currently drops ongoing notifications (`sbn.isOngoing`).
  - Keep them in memory only, by category: `CATEGORY_NAVIGATION`, `TRANSPORT`, `PROGRESS`, `CALL`, `STOPWATCH` and media.
  - Show the newest one.
- **Metric:** hit rate goes up because these launches leave the "guess" pool. Report them as a separate source so the row's metric stays honest.

### 5. Slots that keep their place
Muscle memory today forms only for the dock. With this idea, a predicted app tends to show in the *same slot* every time it's predicted: if Instagram is predicted, it's in slot 3.

- **How:**
  - After ranking, assign the top-N apps to slots with a small assignment problem (Hungarian algorithm, N ≤ 6).
  - It minimises the distance to each app's usual slot, under the constraint that rank 1 lands in the first two slots.
  - Stickiness already does this within one day; this does it across weeks.
- **Why:** the Gajos and Findlater results the design doc cites are about spatial stability.
- **Check:** this changes the UI, not the ranking, so replay can't measure it. It needs an ABAB of its own on unlock-to-app time. Run it after the current experiment.

### 6. Peek
Hold any icon (row, dock or search) and that app's widget rises above your finger. Release to dismiss, or slide onto it to use it. You check the weather, your next event or a delivery without opening the app.

- **How:**
  - The existing `AppWidgetHost`.
  - The first peek of an app asks which of its widgets to use, then binds it.
  - Shortcuts stay on long-press plus drag down.
- **Metric:** time to information. Track peeks that didn't end in a launch as "saved launches".

### 7. Rhythm wallpaper
Instead of generic time-of-day gradients, the wallpaper is drawn from *your* 168-bucket hour-of-week activity:

- your week as a quiet ring or arc;
- the current hour marked;
- tinted by the active mode.

No other launcher can draw this, and it shows the engine at work.

- **How:**
  - A `WallpaperService` that redraws only on visibility change and on the hour, with no animation loop.
  - It costs nothing when not visible, and `make battery` must still pass.
  - A few calm animated variants are optional, and each has a frame budget.

**Parked (proposed, not approved):** learned automations, tiles that remember their values, charge forecast, friction for compulsive reopening, flicking an icon for its deep action. Don't build these.

---

## Part 3: what changes or is cut from the request (agreed 28 Nov 2026)

- **Tiles stay out of the app row.** They get their own strip (part 1 §3), so the app metric stays clean.
- **Two-line, 6-slot rows** are fine, but they make ABAB harder to read. Lock the size during experiments (part 1 §1).
- **Animated live wallpapers** cost battery for decoration. Rhythm (idea 7) is the default, and animation is opt-in.
- **Screenshot, battery and calculator tiles:** cut or replaced. See part 1 §3.

---

## Rules for the next session

- Keep everything that exists:
  - the engine;
  - the row frozen while visible;
  - the performance budgets: cold start, return home < 16 ms, ranker < 8 ms;
  - the experiment, logger and metrics.
- Every new interaction writes raw rows that replay can learn from. Clip type, bounce, people, ongoing, slot assignment and peeks each get a `LaunchSource` or `Feedback` type.
- Privacy:
  - never store clipboard text, notification text or contact names;
  - store only types, salted hashes and ids;
  - still no `INTERNET` permission.
- DataStore holds layout and preferences; Room auto-migrations add tables and columns.
- Tests:
  - JVM: grid packing and resize math, layout persistence, slot assignment (idea 5), bounce detection;
  - Compose UI: edit mode;
  - replay: tiles and people are predicted from history; the clip-type feature on vs off.
- Verify every item on the emulator with screenshots, and with a screen recording for the stack swipe. Install over existing data, then commit and push.
- **Order**, with a check-in after each step:
  1. **Designs → approval.** Use `design-direction` with Northstar Geist for edit mode, the widget grid, the tile strip, the clipboard chip, the people icon, the ongoing pill, the peek, and the rhythm wallpaper.
  2. Home layout, edit mode, and the dock and row options.
  3. Widget grid, resize, picker and stack animation.
  4. Tiles, lock and tile prediction.
  5. Part 2 ideas 1–6, in order (slots that keep their place needs its own ABAB after the current experiment; build it behind a flag).
  6. Wallpaper, including idea 7.
  7. The remaining basics.

  Say plainly what's done and what isn't.
