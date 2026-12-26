# Intervals: design decisions and plan

This file is the source of truth for what was agreed so far (2026-11-16).
Read it before continuing work on another PC or in a new session.

Mockups (all screens, dark + light): https://claude.ai/artifact/9xv7NeynQZCu85moHtEfav
A copy of the mockup source is in `docs/mockups/` (open the `.dc.html` files on the canvas link above to see them rendered).

## What the app is

An Android interval timer, replacing **Hybrid Interval Timer** (`com.hybrid.intervaltimer`), for hangboard / HIIT workouts.
Target: Pixel 8a. UI language: English. Native Android (Kotlin + Jetpack Compose).

## Workout model

- **Workout**: name, tags, warm-up, rounds, **rest between rounds**, list of blocks.
- **No cool-down** (removed on purpose).
- **Rest between rounds** is played only *between* rounds, never after the last one
  (the old app's final rest was useless and inflated the total).
- **Block** = a single series, or a **repeat group** ("Repeat ×N" of a few series).
- **Series**: name, duration, color (12 Material colors from the old app), icon
  (jump, run, stand, weight, warm-up, cool), optional **per side** (left → change N s → right).

Implemented in `core/` (`Model.kt`, `Timeline.kt`), with tests.

### Logged fields (agreed 2026-11-17, not implemented yet)

- A series can **log values**: a list of fields the user defines (name + unit), e.g. **Load kg**, **Edge mm**.
- A field can be **left and right apart** (one value per side, e.g. Load L +10 / R +8), else one value for both.
- Values start from the last session, can be changed **in the rest between rounds** (timer keeps running)
  and are confirmed on the **Finished** screen. Saved **per round** in the journal entry.
- Interval series are **not linked** to a FitNotes-style exercise library (different in nature);
  a manual strength log (FitNotes-like) in the same journal is an idea for later.

## Import from the old app

CSV backup, no header, no quoting, two row types (see `HybridImport.kt`):
- workout: `id,name,warmupSec,cooldownSec,totalSec,rounds`
- interval: `id,workoutId,name,durationSec,,,0,icon,color(signed ARGB int)`

Rules:
- **X · change · X** (same name and time, a *change* in the middle) becomes **one per-side series** X with that change time;
  if the two sides had different colors, the right one is kept as the series' **right side color** (per-side series can have one).
- **"A, rest" repeated + a last "A"** becomes **Repeat ×N with "skip the last rest"** (repeat groups have `skipLast`:
  the last time through, the group's last series is not played). Timing is unchanged.
- **Import again** updates the workouts you never edited (same name, same place, journal links kept); edited ones are added as new.
- If the last series of a workout is named *rest* / *change*, it becomes **rest between rounds** (19 of the 26 workouts; ~31 min of useless rest removed in total).
- Repeated patterns become **repeat groups** automatically (e.g. hang/rest ×3 + hang).
- Cool-down column is ignored (always 0 in the real export).
- Verified on the real export: 26 workouts, every new total = old total − final rest.
  Run: `./gradlew :core:test -Pintervals.csv=/path/to/tutto_hiit_hybridInterval.csv`
  (the real export is NOT in the repo; a 4-workout sample is in `core/src/test/resources`).

## Screens (see mockups)

Bottom bar (2026-11-18, option **D**, to confirm after trying it): **Today · Intervals · Gym · Journal**; Stats inside the Journal,
Settings as ⚙ at the top right. **Today** (home, mockup "Home · Today"): the last 7 days (strip per day, tap = that day in the
Journal), Quick start (recent workouts and groups; the big **Intervals ▶** / **Gym ▶** buttons were removed 2026-11-18: they only switched tab), Done today. **Built 2026-11-18**:
the app opens on Today; the Journal has **Calendar | Stats** at the top; ⚙ (Settings) on Today, Intervals, Gym and Journal.
Quick start = the 4 most recent among interval workouts (▶ starts the player) and groups (▶ starts the group on today in the Gym tab).
(Before: Intervals · Gym · Journal · Stats · Settings, 5 tabs.)

Improvements (2026-11-17, in the mockups): each workout card shows **last time** (date, rounds, logged values;
yellow dot if stopped); **Finished** compares each logged value with last time ("▲ 2.5 kg") and marks records (PR);
new **Progress** screen per workout: a graph per logged field (left vs right) and records.

1. **Workouts list**: search, tag filter chips, cards with name, total, mini colored bar of one round, play button, "New workout".
2. **Edit workout** (v2, agreed 2026-11-17, mockup "Edit workout v2"): in **play order**: name, tags, big total; **Warm-up** row;
   the box **Each round ×N** (rounds stepper on the box) with the series and repeat groups inside (group header: Repeat ×N ▾,
   "0:15 each · 0:57 in all", menu: skip the last series the last time / ungroup); a skipped series says "not the last time";
   per-side series shown as left · change side · right; + Work / + Rest / + Other at the bottom of the box (selection actions there too);
   then **Rest between rounds** ("3 times · never after the last round"); the round as a colored bar at the end.
   Swipe a series to delete; long-press to select → *Repeat ×…*, *Duplicate*, *Delete*. Quick add *Work* / *Rest*.
   Duplicate a whole workout (from the list menu).
3. **Edit series**: header in the series color, name, big duration with ± , color, icon, **per side** (change time), **Log** (own fields, left/right apart, add field), sound switches.
4. **Player** (chosen: **big concentric disc**):
   outer ring = series of the current round as segments sized by length (done = grey, current thicker, dot marker,
   rest between rounds = thin teal arc); **inner thin ring = the rounds** (done = grey, left = purple, the current one
   empties as it runs); inner disc filled with the series color showing icon, name and the time.
   All ring segments have **rounded ends** (gaps kept the same width).
   **Last 3 seconds**: the time becomes a big 3 / 2 / 1; each number starts huge in the center,
   shrinking to its size in ~0.4 s (starts 4x bigger and faint, shrinks into the center with no drop, solid at the end; two-tone: in the disc color outside the disc, dark/white inside for contrast - option D of https://claude.ai/artifact/L3yeuVckD9uTiJQVpXf1sa). Live demo: 4c on the canvas.
   **Where you are** (2026-11-19, option 6 of https://claude.ai/artifact/TiN6U7ZHbLVJa5iVWKSmpM): a small "k/n" chip rides
   next to the dot outside the series ring = work series of this round (rests, change side, round rest and warm-up do not
   count; a series whose name has "rest" or "change" is a rest; both sides of a per-side series are one; during a rest it
   keeps the last number); a purple "r/n" chip sits on the rounds ring where it goes from grey to purple (hidden with 1 round).
   Setting: Settings › Workout › "Series and round numbers" (on by default).
   **New series**: the disc inflates from the center, fast (~0.25 s, tiny overshoot), with its text.
   **Disc animation** setting: **Calm** (default, demo 4c) or **Crazy spin** (demo 4d): at every new series the disc with its name and time whirls
   1.5 turns and settles (~0.7 s), the series ring swings back and the rounds ring the other way. No always-spinning mode. Demo: 4d.
   **Workout end** (both settings): the disc flips like a tossed coin around its vertical axis (~3.5 turns, ~1.4 s,
   lifts a little mid-flip) and lands on its back: purple, "done ✓". Then the Finished screen.
   Round x/y, remaining, series x/y, "Next" card, whole-workout progress bar, previous / pause / next.
   **Landscape layout** for viewing from far away. **No "Get ready" 3-2-1** (removed 2026-11-18: the warm-up is the get-ready); instead a 1 s **opening** (disc grows, rings come out from behind it) before the clock starts. **No color flash** (removed).
   **No extra disc animations** in v1; only the "Liquid / bubbles" demo is kept on the canvas, maybe later.
   **Rest between rounds**: countdown plus − / + for the logged fields of the next round (4b on the canvas).
5. **Import**: file card, summary, list with new total and old total struck through, "Import N workouts".
6. **Journal**: month calendar (Monday first), dots per session, month totals, sessions of the selected day
   (time, length, completed / stopped in round x, **note**). Sessions are logged automatically, with their logged field values (load, edge…). No manual sessions, no RPE.
   **Search** (2026-11-30, mockup `intervals-journal-search-tags.html`, option D; ready-made chips A–C discarded): the lens opens one field that looks in
   exercises, tags (gym and Intervals), workouts, set notes (quick tags are in them), session and day notes, "stopped". Several words = all on the same
   set or session; the day's note counts for the whole day. Typing marks the days; the keyboard's Search opens the latest one; "N days found · M this month"
   with ‹ › replaces the totals. Logic: `journalItems` / `findDays` in core.
   **Back to today** (2026-12-01, mockup `intervals-today-navigation.html`, 0): the Journal tab's icon is a calendar with today's day; on another day it is
   filled with a yellow dot, and a tap on it (already on the Journal) goes to today; an open search stays. Discarded: a Today button (`intervals-journal-today.html`),
   the list of today's exercises in the log (2a, 2b), a resume bar (3).
7. **Stats**: Week / Month / Year; time, sessions, completed; minutes per week chart; most done workouts.
8. **Settings**: theme (System / Light / Dark), accent color (purple default), voice names + language, beeps, volume,
   lower music during cues, disc spin (circular slider, 5 stops), keep screen on, lock controls; import, **backup to file**, **restore**.
9. **Finished**: completed disc, time / rounds / series, **logged values to confirm** (per side, *Set per round*), note for the journal, *Repeat*, *Save to journal*.

Style: **pure black** backgrounds in dark mode (OLED), Space Grotesk-like numbers, and a four-color palette (agreed 2026-11-17, "Palette" board):

| Color | Hex | Role |
|---|---|---|
| Purple | `#7C3AED` (light `#6D28D9`) | The app: buttons, selected tabs/chips, rounds left, this week in charts |
| Pink | `#E91E63` | Work: default for new work series, minutes in Stats, completed sessions and journal dots |
| Yellow | `#FFC107` | Rest: default for new rest series, stopped sessions (fill only in light mode, with dark text) |
| Teal | `#00BFA5` (light text/icons `#00897B`) | Breaks: warm-up, rest between rounds, change side, get ready; second series in charts |

The series color picker shows these four first, then the other Material colors.

Not wanted (for now): sharing workouts, reminders, home-screen widget, smartwatch, Health Connect.

## Gym: strength log (mockups G1–G8, agreed so far 2026-11-17, not implemented)

Replaces FitNotes. Same look as the rest of the app, as simple as possible.
- **Placement: own Gym tab** (G1). Tabs: Intervals · Gym · Journal · Stats · Settings. (switch option rejected, removed.)
- **No preset list, no categories**: you create your own exercises.
- **Exercise = name + what you write down**: weight, reps, time, distance, or your own field.
  - Weight can be **+ added** or **− assist** (e.g. Deloaded One Arm Pull-Up: weight taken off).
  - **Left and right apart**: one exercise, each set is L or R; "Both" logs one set per side with the same values;
    after a set it switches side. Never separate "(Left)" / "(Right)" exercises.
  - **Bands** (kept simple, not used often): one row of color dots on the log screen, tap to add or remove, long press for one more (×2);
    shown strongest → lightest (green, purple, black, red, yellow). No band picker screen, no bands graph or records.
  - **Rest clock counts up** (not a countdown), starts when a set is logged. Each exercise has its own rest target:
    at the target it buzzes / notifies, then keeps counting so you see how long you really rested.
    The real rest before each set is saved; shown on the set ("rested 3:25"), in history and in Stats (average vs target).
- **Edit exercise**: rename (history kept), notes, fields, **step for − / +** per field (weight 0.5 / 1 / 1.25 / 2.5 / 5 kg,
  default 2.5, imported from FitNotes), left/right, rest, groups; **merge** another exercise into it (backup first); delete (asks first).
- **Log screen (G2, agreed clean style)**: header shows last time; text tabs with underline; big tiles side by side
  (weight | reps, big − / +); one "Log set" button + note button; small teal rest pill; sets as plain rows
  (number, value, rest on the right), tap a row to edit / add a note. Bands = full-width row of dots.
- **Free logging by default**: no targets, no "3 / 4", no empty "to do" sets; an exercise shows the sets done and
  "last time N sets" as information. **Plans are optional**, per exercise inside a group ("4 sets" or "3 × 8 @ 40 kg"):
  only then planned sets show as grey outlines; going over or stopping early is fine, no warnings.
- **Swipe between days** on Today (← yesterday, the day before…; arrows too), past days open the same way, editable.
- **Today layout (chosen, "C+")**: one card per exercise with a small table Set · kg · reps; identical sets in a row
  are one row with a pink ×N ("2–4 · 80 · 5 ×3"), same-value left/right too ("L R … ×2"); pink set count next to the name;
  "last time N sets · top set" under the table; the exercise you're on has a purple outline + "now"; PR rows get a yellow PR.
  Logging happens inside the exercise (tap the card), not from Today.
- **What you trained** (Journal / calendar): **day strip** chosen: each day a small bar split by exercise, sized by sets, colored by group.
- **Set boxes** (Today, group in progress, history): equal grid boxes, label on top (set number / L / R, ✓, PR), value below;
  identical sets in a row become one box with a ×N badge ("1–15 · +25 × 10 ×15"); on Today max 2 rows, last box "+N more";
  long values (bands, decimals) get smaller text.
- **Quick notes per set**: tags (Max, Bad form, Assisted, Failed, +½ rep, your own) + free note.
- **Variants stay separate exercises** (Block Pulls Squeezed, Pull Up (Second Half)…).
- **Groups** of exercises (Pull day, Legs…), started from **Add exercise or group** (G9, "Start a group" section); Today stays clean.
- Per exercise: **Log · History · Graph · Records** (History = every workout, newest first, tap to edit) (graphs and records as in FitNotes, only those that fit the exercise):
  - Graphs per workout (no estimates: removed 2026-11-19, not wanted): max weight, volume, total reps, max reps,
    weight for N reps, max time / distance; plus ours: left vs right on one graph, real rest vs target.
    Periods 3 M / 6 M / 1 Y / All, trend line; chosen graph remembered per exercise. **The number is written** (2026-11-30, mockup
    `intervals-graph-value.html`, A): the picked day's value big above the graph (L and R each), ▲ / ▼ vs the time before, best on the right; the last day
    is picked at first, tap or drag for another (purple line); round numbers on the axis; the day's box adds the sum "= 37 reps" (warm-ups left out).
  - Records: real heaviest weight per rep count (beaten ones faded). PRs = heaviest weight (least assist), **or more reps at the heaviest weight** (2026-11-30: 40 × 5 beats 40 × 4;
    more reps with fewer kilos is not a PR), real sets only. The yellow points of the Max weight graph are the weight alone.
- **Import from FitNotes**: from the `.fitnotes` backup (SQLite; the CSV export has no comments).
  - Merge "(Left)"/"(Right)" pairs into one per-side exercise (11 pairs; one-side-only ones become per-side too).
  - Comments become data: "L"/"R" → side, band emojis (🟢🟣🔴⚫🟡, "nero", "green+purple"…) → bands,
    the rest kept as notes **exactly as written (Italian)**.
  - Suggest groups from exercises done on the same day; skip unused exercises and categories; recompute records.
- **Your specifications** (2026-11-19): an exercise can have its own specs, e.g. *Width* (number, mm, step 5) or
  *Grip* (choice: open / half crimp / full crimp). Added in Edit exercise ("+ Add specification"; a spec's name is fixed once made,
  the sets keep their values under it). On the log screen a number spec is a tile with − / + (tap to type), a choice a row of chips
  (tap again to clear). Each set keeps its values (`GymSet.specs`, DB v5 column `specs`), starting from the last set; shown first
  in every set text ("40 mm · thumb · 20 × 5"); sets with different specs never merge into one ×N row.
  Not yet: records / graphs split by spec (e.g. max at 40 mm vs 50 mm).
- **Add exercise list** (reorganised 2026-11-19, chosen option "sections + L/R filter"): search + "+ New" (a side filter was tried and removed);
  Start a group on top; then folding sections, each exercise once: Done today (open), Recent = 14 days (open), one per group,
  Everything else A–Z (closed). Each row: name, L·R badge, "✓ N sets" if done that day or the last day. Logic: `pickSections` in core.
- **L and R colors** (2026-11-19): pink = L, teal = R everywhere (as the graph lines): side switch, highlighted set column, row labels.
- **Variants** (2026-11-19, mockups G19a–c): an exercise has its own variants (Squat: deep / half / normal; Pull Up: full /
  upper half / lower half). Log: a row of the variants on top, staying on the last one used; "Log set · normal"; the day's sets
  split into one box per variant (the current one outlined, "now"). Each set keeps its variant (`GymSet.variant`, DB v6; a set
  without one counts as the first). Edit exercise: add, rename (its sets follow on Save), move up, remove only when it has no sets.
  Merge an exercise into one with variants = choose which variant its sets become (e.g. Barbell Squat → Squat "normal").
  History / Graph / Records: filter All / each variant; records per variant. Set text: "normal · 90 × 5".
- **Free timer for timed sets** (2026-11-19, mockup G18, no ring/disc): exercises with Time get a full-width card instead of the
  Time tile. Ready: the time (tap to type) + START (teal). Running: counter with tenths on a card in the side's color, "last time
  0:18 on the left", STOP (pink), screen kept on, Log set waits. Stopped: measured time rounded to the second, − / + 1 s,
  Time again; Log set saves it and the card is ready again. (G17g "sets by kilos" was tried and discarded.)
- **Bands are a specification** (2026-11-19): a choice spec can be **"several"** (tap = ×1, again ×2, again none; value
  "green+purple+purple", text "green+purple×2") and each option can have **a color you pick** (palette in the spec dialog).
  The built-in BANDS field is gone from the forms; old data converts once at start (`upgradeGym`: exercises with BANDS get the
  "Bands" spec = green / purple / black / red / yellow with the old colors, all editable; sets' bands move into it). Backups and
  FitNotes imports convert the same way. The log screen shows the options as chips with their color dot.
- **Assisted = negative weight** (2026-11-19): no "assisted" switch; − goes below 0 (−20 kg = 20 kg taken off). "Heaviest",
  records and PRs work the same for every exercise (−20 beats −25). Old data with the assist flag is converted once at start
  (`convertAssisted`; backups too, `withNegativeAssist`); FitNotes "Deloaded / Assisted" exercises import negative.
- **Edit exercise** (2026-11-19): no notes field (old notes kept); step for − / + and rest target are one line each with the value,
  tap = a dialog (step: presets 0.5 / 1 / 1.25 / 2.5 / 5 or any number; rest: the presets + wheels time dialog).
- **Sets during a workout** (2026-11-19, mockup G17f chosen over G17a–e): the log screen's sets are **blocks by load**
  ("45 kg · 40 mm" with boxes 5 · 5 · 4 = reps, or the time for time-only exercises). Per-side exercises: **two columns L | R**,
  the side selected at the top highlighted (purple border, "next"), the other dimmed; Both = both highlighted. Two-sided
  exercises: one column. A box with a pink edge has a note; tap a box = that set (tags, note, edit values, delete; the dialog shows
  the real rest). Logic: `loadBlocks` / `boxText` / `loadText` in core.
- Weight and other tiles: long values (15.25) get a smaller font so the number and its unit stay on one line.
- **Each side remembers its own values** (2026-11-19): on a per-side exercise, L starts from the last L set (today, else last time's
  first L), R from the last R; switching side on the log screen reloads that side's values.
- Not wanted (from your FitNotes data, never used): routines, body weight, measurements, goals, plate calculator.

## Gestures (2026-11-26, mockup `docs/mockups/intervals-gestures.html`, built to try: B C D E1 F)

Every gesture is a shortcut: the button that exists today stays, TalkBack gets the same action, a small vibration when it fires.
- **No volume-button remote** (rejected).
- **B Swipe the disc** in the Player: → next series, ← previous (turned around after trying it), Undo after a skip. An option in Settings › Player, **off** by default.
- **C Hold ✕ 1 s to stop**: a red ring fills around ✕ and the disc. A short tap on ✕ (and Back) still asks "Stop the workout?",
  whose text now gives the tip.
- **D Drag up / down on the disc during any rest** (rest series, change side, rest between rounds), this time only.
  Step = about a tenth of the rest as saved, as 1, 2, 5, 10, 15, 30 or 60 s (`restStepSec`: 10 s → 1, 1 min → 5, 2 min → 10,
  5 min → 30); after 5 steps in one drag the step doubles. (First built for the rest between rounds only, ±15 s.)
- **E Swipe on logged sets**: built as **E1** to try: swipe a load line → one more set like its last, ← deletes its last (Undo);
  per side a line is a round (L + R), so the swipe repeats or deletes the round. Other options were E2 (swipe a single square)
  and E3 (a dashed + square at the end of each line).
- **F Drag the weight / reps** sideways (a ruler, one step per tick), hold ± to repeat: to try.

## Force sensor: Open-Crimp (agreed 2026-12-22, mockup `docs/mockups/intervals-open-crimp.html`)

An optional finger-force sensor (Open-Crimp: ESP32-C3 + ADS1220 with the stock Crimpdeq v4.1 firmware, Tindeq Progressor BLE protocol,
up to 1000 samples/s). Without a sensor Intervals works as today. No separate Android app: the sensor code is the `:opencrimp` module;
use without Intervals will be a separate PWA later. The sensor accepts **one connection at a time**.
- **Before the workout**: an optional *Force sensor* card in the setup (Connect, Tare; "uncalibrated" until calibrated with known weights).
- **Per series, a Force mode** in the series editor: **Off**, **Intervals** (default: the timer starts at the beep as today, the force is only recorded),
  **Hold at load** (target kg, band **± 5 %**, **max wait 10 s**, all editable). *Max pull* (a separate peak test) comes later.
- **Recording**: only work series, with ~1 s before and after; one curve per hold (round · rep · side), never in `LoggedValue` (it has no rep).
  Curve in a private file, metrics in Room.
- **Intervals mode, player**: under the disc: force now, peak of this hold, last 5 s. If the sensor drops, the timer goes on and the hold is marked incomplete.
- **Hold at load, player**: the disc waits ("Pull to 20 kg"); the count of the series' seconds starts when the force stays in the band for 0.3 s,
  dated from when it entered; then **all x seconds** are counted (the workout gets longer by the wait). Not reached in 10 s: the count starts anyway, the hold is "late".
  In the band: green disc; out for more than 0.3 s: red disc, **beep + vibration**; leaving never ends the hold. Time in and out of the band is saved.
- **Pull start: 2 kg** (editable), end when below for 0.2 s (as Frez and the Crimpdeq app). **Time to peak is from the pull start**, not from the beep.
- **Finished / Journal**: per hold its curve; Intervals mode: peak, time to peak, average, held; Hold at load: seconds in band, reached in, average, out of band. Export CSV (`time_s,force_kg`, like the Crimpdeq app).
- **Force screen**: quick test without a workout: connect, tare, rate, live, *Connection* card (told by the data: received, lost, late; signal in dBm next to it), record, export. A tap opens the **Connection** debug screen (mockup `docs/mockups/intervals-force-connection.html`, agreed 2026-12-26): signal, delay and data on one time axis, 1 or 5 min. One export with everything: `time_s,force_kg,signal_dbm,delay_ms,lost_before` (`LinkWatch.kt`, same as open-crimp `web/connection.js`).
- Later, in order: RFD, peak in Progress / records, left/right asymmetry, target band in Intervals mode (% of the last Max pull), average and impulse for repeaters,
  Max pull test and %BW, critical force test, hold started by the pull. Plan: `open-crimp/tasks/brainstorming-opencrimp-mvp-features.md`.
- Status: [x] mockup agreed · [x] `:opencrimp` decoding, clock unwrap, pull stats, band tracker, quality, CSV + tests ·
  [x] BLE link (`ForceLink`) + first Force screen (⚙ → Force sensor; tested on the Pixel 8a) · radio spike filter removed 2026-12-26 (the spikes came from a supply diode in the sensor, now gone) · [ ] curves in Room/files · [ ] series editor + player · [ ] Finished / Journal.

## Energy efficiency (agreed goal: very efficient)

- Pure black in dark mode; screen kept on only during a workout.
- No polling: the timer sleeps until the next event (series change, beep, voice); based on `SystemClock.elapsedRealtime`.
- Foreground service + partial wake lock only while a workout runs; released on pause / finish; long pause auto-stops.
- Voice lines pre-synthesized at start (TextToSpeech → files), SoundPool for beeps, audio focus "duck".
- Redraw only the disc; ~1 update per second when no animation.
- No network, no analytics, no background jobs. Measure with Android Studio Energy Profiler.

## Tech stack

- Kotlin 2.4, Jetpack Compose (BOM 2026.09.00), Material 3, AGP 9.5 (built-in Kotlin), Gradle 9.9 wrapper.
- `core/`: plain Kotlin/JVM (model, timeline, importer), unit-tested.
- `opencrimp/`: Android library for the force sensor (Crimpdeq decoding, pull and band maths, later BLE); tests run on the PC with two real recordings.
- `app/`: Android, minSdk 26, compile/target 37.
- Planned: Room (database), foreground service (timer), TextToSpeech, SoundPool, Storage Access Framework (import / backup JSON).

## Plan / status

### To clean up later (2026-11-19, keep until the user says so)

Safety copies made while changing the phone's gym data by hand (groups, Deep → normal squat sets, Squat variants):
- on the phone, in the app's private folder `databases/`: `before-groups.db*`, `before-squat.db*`, `before-variants.db*`, `before-pinch.db*`, `before-warmup.db*` (2026-11-24: the 243 deep squats before the first normal set of a day tagged Warm-up), `before-deadlift.db*` (2026-11-24: 128 Deadlift ramp-up sets tagged Warm-up: the lighter sets before the first set at the day's most-done weight; 27 Jan only 70×5, 30 Jan up to 100), `before-ohp.db*` (2026-11-24: 26 Overhead Press sets under 35 kg before the first 35+ set tagged Warm-up; 29 Jan only the 20×10), `before-box.db*` (2026-11-24: Pike Push Up got variants normal / box, the 56 sets merged from Box Pike Push Up back as box), `before-parallettes.db*` (2026-11-24: "parallettes" put back in Pike Push Up's variants after Save overwrote it), `before-unmerge.db*` (2026-11-24: One Arm Pull First Half taken back out of Pull Up, its 29 sets back), `before-hold.db*` (2026-11-24: One Arm Pull Up's variant fields and Bands spec), `before-groups2.db*` (2026-11-24: One Arm Pull Up as groups Range + Help), `before-nohelp.db*` (2026-11-24: Help removed: the minus is the deload, a dot is the band; 8 colorless band sets noted "band?")
  (about 1.8 MB; the app ignores them). Remove with
  `adb shell "run-as app.intervals sh -c 'cd /data/data/app.intervals/databases && rm before-*'"`
- on the Windows PC: the folders `C:\Users\franc\PycharmProjects\intervals-phone-backup-*` (also the one from 2026-11-18).

### Asked 2026-11-18, intervals part (done)

- [x] **Times without typing**: every time (series, change side, warm-up, rest between rounds, gym time) opens a dialog with
      preset chips (0:05 … 5:00) and two snapping scroll wheels, minutes | seconds; tap a row to jump to it. No keyboard.
- [x] **New workout starts empty** (no series, 1 round, no name).
- [x] **Workout list: tap a card = start**, the pencil on the right = edit.
- [x] **Finished: "Discard"** (top left) with "Discard this session?": nothing goes in the journal.

- [x] Mockups agreed
- [x] Step 2: project setup, data model, timeline, CSV importer + tests (all passing)
- [x] Mockups for logged fields (series editor, rest between rounds, finished)
- [x] Player details: rounds ring, rounded segments, last 3 s drop-in, no flash; palette (purple, pink, yellow, teal)
- [x] Step 3: Room database + repository (with logged fields per round and side); backup / restore JSON
  - `core/`: `LogField` on a series (+ say name / beep switches), `Session` + `LoggedValue` (`Journal.kt`),
    `AppSettings` (`Settings.kt`), backup format `intervals-backup` v1 (`Backup.kt`; unknown keys ignored, newer version refused)
  - `app/data/`: Room tables workouts (content as JSON), sessions, logged_values, settings; schema in `app/schemas/`;
    `IntervalsRepository` is the only way the screens touch data (add / edit / duplicate below / reorder / delete workouts,
    import, sessions per month, notes, last values for the next session, settings, export / restore backup).
    Deleting a workout keeps its sessions (unlinked, name kept). A bad backup file changes nothing.
  - Tests: 16 in `core`, 8 database tests in `app` (Robolectric, run on the PC); with the gym (2026-11-18): 40 in `core`, 12 in `app`
- [ ] Step 4: screens (in progress)
  - [x] Theme (palette, light / dark / system), line icons from the mockup paths, 5-tab bottom bar
  - [x] Intervals list: search, tag chips, cards (total, round bar, info), long-press menu (edit, duplicate, move, delete), import Hybrid CSV, empty state
  - [x] Edit workout: name, tags, warm-up, rounds, rest between rounds, round bar + totals, series list with repeat groups,
        long-press select → Repeat ×…, duplicate, move, delete; + Work / + Rest / custom; discard / delete confirm
  - [x] Edit series: name, time (± 5 s, tap to type), 12 colors, 6 icons, per side + change time, log fields (unit, left/right apart), sound switches
  - [x] Settings: theme, disc animation, sound, workout options, import, backup to file, restore (confirm; bad file changes nothing)
  - [x] List: multi-select (long-press) → Tag… (tri-state for several workouts), Duplicate, Delete; ⋮ → Reorder (drag handles)
  - [x] Tested on the Pixel 8a (adb over USB): import of the 26 Hybrid workouts, editor, player, settings
  - [x] Journal: month calendar (Monday first, dots pink = completed / yellow = stopped), month totals, sessions of the day
        with logged values and note (tap = edit note, long-press = delete)
  - [x] Stats: Week / Month / Year, time · sessions · completed %, minutes chart (current period purple), most done workouts
  - [x] Workout cards: "Last: Tue · 4/4 · hang · Load L 10 · R 8 kg" (yellow dot if stopped), "Never done yet"
  - [x] Gym 1: data model + FitNotes `.fitnotes` importer + import preview (Settings or empty Gym tab)
  - [ ] swipe-to-delete in the editor
- [ ] Step 5: player (in progress)
  - [x] core: play state at any time, cues (names, 3-2-1 beeps, end), previous / next (tests)
  - [x] player screen: disc (series ring sized by time, rounded ends, current thicker, dot; rounds ring inside emptying;
        disc in the series color, inflates at each new segment; last 3 s number drops from big), Next card, progress, pause / previous / next,
        opening animation (was Get ready 3-2-1), stop (confirm, saved as stopped); voice (TextToSpeech) + beeps (ToneGenerator), music lowered only during cues
  - [x] Finished: done disc, time / rounds / series, logged values (start from last time, ▲▼ vs last time), note, Repeat, Save to journal
  - [x] foreground service (mediaPlayback) + partial wake lock only while a workout runs; notification on the lock screen
        with series, round, live countdown (system chronometer, no per-second updates), Pause / Next; the running workout lives
        in the Application (survives the activity); screen off: the clock sleeps until the next cue / segment (no 10 Hz ticking)
  - [x] **Disc spin**, a circular slider in Settings (drag the knob or tap a stop; a small disc in the middle shows it):
        0 No spin (only the inflate, default) · 1 A little (quarter turn) · 2 More (one turn, rings sway) ·
        3 Crazy (1.5 turns, the series ring swings back and the rounds ring the other way) · 4 Always (the disc with its numbers
        and the rings turn slowly all the time, each ring its own way; redraws continuously while on screen).
        Setting `spin` 0..4 (older settings: Calm = 0, Crazy spin = 3).
  - [x] Coin flip at the end of a completed workout (both settings): the clock freezes, the disc turns 3.5 times around its
        vertical axis (1.4 s) with a small lift and lands on its back, purple "done ✓"; then Finished (stopped workouts: no flip)
  - [ ] landscape,
        rest between rounds editing of logged values (4b), set per round
- [ ] Step 6: install on the Pixel 8a, real workout test, energy profiling
- [x] Gym mockups G1–G16 (placement: own tab)
- [ ] Gym (in progress, 2026-11-18)
  - [x] `core`: `Exercise` (fields, per side, assist, weight step, rest target, notes), `GymSet` (day, order, side, weight, reps,
        time, distance, bands, note, real rest), `Band`; `dayRows` (identical sets in a row = one row ×N), top set, set text
  - [x] FitNotes importer (`FitNotesImport` in core, `FitNotesReader` reads the SQLite file in app): (Left)/(Right) pairs → one
        per-side exercise, one-side-only ones per-side too; comments → side / bands (emojis win over color words) / note as written;
        unused exercises skipped; fields from the FitNotes type (0 weight+reps, 3 weight+time, 7 reps, 9 time) + bands;
        weight step and rest from FitNotes; assist guessed from the name ("Deloaded", "Assisted").
        Real backup (2026-11-18): 275 days, 5,233 sets, 65 exercises (87 unused skipped), 11 pairs, 4 one-sided;
        comments: 377 sides, 161 bands, 26 notes. Check: `./gradlew :app:testDebugUnitTest -Pfitnotes=/path/to/file.fitnotes`
  - [x] Database v2 (tables `exercises`, `gym_sets`; Room auto-migration from v1, data kept); gym in backup / restore
  - [x] Import preview: days / sets / exercises, comments → data, pairs, skipped; replaces the gym log only on Import (warns how many sets)
  - [x] Gym tab: one page per day (today first, older to the left: swipe or arrows); a card per exercise with
        Set · kg · reps table, identical sets ×N, L R labels, band dots, notes, "last time N sets · top set"
  - [x] Log screen (G2): last time in the header; L / R / Both (after a set it switches side; Both writes L and R);
        tiles with − / + (weight by the exercise's step, reps 1, time 5 s; tap the number to type), band dots (tap = on / off, long press = one more);
        Log set; rest clock counting up from the last set today, buzz once at the rest target (VIBRATE), real rest saved on the set;
        the day's sets ("rested 2:10", note); tap a set: quick tags (Max, Bad form, Assisted, Failed, +½ rep), note, edit values, delete (asks)
        - shortcut: the rest clock is in memory, a rest across an app restart is not saved
  - [x] Add exercise (G9 without groups): search, recent first, all A–Z, "+ New exercise" (name, fields, left/right apart, assist)
  - [x] Gym day: tap a card = log that exercise on that day (past days editable); "+ Add exercise" at the end
  - [x] Journal: swipe between months (one per swipe), the selected day follows
  - [x] Journal: purple dot on gym days (pink / yellow = interval sessions), a gym day counts as a session and a day trained;
        the day's Gym card lists each exercise with its sets ("90 × 5 (5 sets)") and the notes; tap = that day in the Gym tab
  - [x] Exercise tabs **Log · History · Graph · Records** (`GymStats` in core, tests):
        History = every day newest first (rows ×N, notes, rests; tap = open that day);
        Graph = chips for the graphs that fit (max weight / least assist, volume, max reps, total reps,
        longest time, rest), 3 M / 6 M / 1 Y / All, per-side exercises draw left (pink) vs right (teal), records yellow, trend dashed, tap = that day;
        Records = heaviest per reps (beaten faded); holds / reps-only / bands: longest, most reps, heaviest
  - [x] Edit exercise (pencil on the log screen): name (history kept), notes, fields, weight step chips, rest target chips,
        left/right apart, assisted; "In your log: N sets since …"; merge another exercise into it (similar names first, confirm);
        delete with its sets (confirm). Tested in the database tests.
  - (removed 2026-11-22 with the Journal as home) Journal filter chips All / Gym (purple) / Intervals (pink)
  - [x] Stats: Intervals · Gym · Both tabs; Gym = gym days / sets / exercises in the period, gym days per week (12 weeks, this week purple),
        recent records (30 days, each exercise's main graph), most trained (Sets · Days · Reps, with total time for holds)
  - [x] Groups (database v3, table `gym_groups`, in backups): Add exercise starts with "Start a group" (▶, exercises listed, pencil = edit)
        and "+ New group"; group editor: name, exercises in order (up / down / remove, + Add exercise), optional plan per exercise
        (sets and/or a note, "plan: 4 sets · 3 × 8 @ 40 kg").
        The FitNotes import creates suggested groups (exercises done together on ≥ 3 days, named after the main one, "Deadlift day").
        Shortcut: the started group is kept in memory (after an app restart, the sets are still in the day log).
  - [x] Journal like G12 + the chosen day strip (its filter chips were removed 2026-11-22); calendar gym days show a **day strip** (split by
        exercise, sized by sets, colored by group; grey = no group), interval sessions keep their dots; soft selected day;
        gym card "Gym · Legs · Shoulders" with records ("1 PR"), a labeled strip ("DS 13 · BBS 3 · Dea 4") and the sets.
        Groups have a color (soft palette, auto by position, changeable in the group editor).
  - [x] G10 group run: elapsed time, exercise and set tiles, PRs, next exercise, and add an exercise for the day.
        The exercise log and group share the rest clock. It buzzes at the last exercise's target and plays the app's own end tone (not the one picked in Settings, which may be the phone's message sound; 2026-12-01: as Hybrid does, on the media
        volume, so also on vibrate and from the speaker; volume and "Lower music" as set). Until the target a foreground service (`RestService`) keeps
        it audible with the screen off (Android 17 silences apps in the background); the buzz is an alarm vibration, others are dropped in the background. The rest (clock and notification) no longer says what is next (removed 2026-11-30: in the gym it is only a guess).
        The group, clock, and exercise history use light-mode colors.
  - [x] G11 finish recap shows the start and end times, elapsed time, sets, PRs, and each exercise's previous logged day.
        Save to journal opens the date in the Journal. The optional gym day note is shared by groups on that date and included in backups (database v4).
  - [x] Several sets selected: everything they share can be changed for all (variant, choices, set-up, and now kg / reps / time /
        distance); a number that differs shows "–" and stays each set's own. "Update N sets" + Undo (`commonNumbers` / `applyNumbers` in core).
  - not yet: groups suggested from the import, records recomputed (FitNotes PR flags not imported)
- [x] App icon: week ring Mon-Sun (pink intervals, purple gym, grey missed) around a purple disc with the "done" check (options: https://claude.ai/artifact/1z82bwzzMouzMLoaQFaDhY, chosen H with E's purple disc); adaptive + themed icon in res/drawable/ic_launcher_*.xml
