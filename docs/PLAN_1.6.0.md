# Fernday 1.6.0 (25) "Everyday": smoother days, sound, habits, journal, widget, lock

## Context

Owner asked for more quality of life and functionality. 1.5.0 (24) is **live on Play**. Full code audit done 2026-12-01.
Owner's picks: one big 1.6.0 = QoL pass + **sound effects** (own idea: "app is fully silent") + **history & journal** + **home-screen widget** + **custom habits** + **app lock**.
Not picked, so not here: backup/restore, share cards + year in review, breathing, weight log (stay in `docs/ROADMAP.md`).

### Bugs found in the audit (all fixed here)
| Bug | Where |
|---|---|
| Comma-decimal phones (RU/HY/DE): sleep goal shows "8,0", any edit strips the comma → "80" → saved as 14 h. Food amounts, height, weight can't take decimals at all | `ProfileScreen.kt:448,522`, `BodyMetricsInput.kt:45,48`, `FoodAmountDialog.kt:81`, `QuickLogDialogs.kt:94`, `FoodAddScreen.kt:435` |
| Time wheel: scroll away and back to the original value → wheel shows it, old scroll value is saved (stale `value` capture) | `NotificationsScreen.kt:843` |
| Rotation, dark-mode switch or process death wipes a half-done check-in; X discards it | `CheckInScreen.kt:121-131` (`remember`) |
| Ignored water reminders pile up (5 notifications); check-in reminder stays in the shade after checking in | `NotificationWorker.kt:342`, `StreakRepository.kt:92` |
| Meals logged for a past day are stamped with now | `LogRepository.saveMeal` |
| Yesterday's steps freeze at check-in time if the app isn't reopened that night | `DashboardScreen.kt:219` (today only) |
| Profile flashes a spinner and jumps to top after every save | `ProfileScreen.kt:106,169` |
| Greeting and aurora keep the time of day the app was opened at | `DashboardScreen.kt:453`, `Effects.kt:133` |
| Insights and Move show 0 for unknown steps/sleep | `InsightsScreen.kt:101-103`, `MoveScreen.kt:161` |
| System Back on Food/Move/Insights closes the app | `MainActivity.kt` MainTabs (no BackHandler) |
| Rest timer is lost when you leave the player | `WorkoutPlayerScreen.kt:94` (in the VM) |

### Decisions
1. **New data stays on the phone**: `day_entries`, `habits`, `habit_logs` are never sent to Firestore, so no Data safety change and no `firestore.rules` change. Workout `notes` become editable → drop `"notes"` from `FirebaseSync.syncWorkout` so they stay local too.
2. **No new permissions, no new dependencies.** Merged-manifest permission list must equal 1.5.0's.
3. Notes/tags live in `day_entries`, not `check_ins`: a note never creates a check-in, so streaks stay derived from check-ins alone.
4. A past check-in can be **edited**; a past day without one still can't be checked in (only yesterday until noon).
5. Steps/sleep precedence: Health Connect known > typed in (`day_entries`) > check-in row.
6. Habits never feed `HealthScore` (VERSION stays 2) or the streak.
7. Calorie rule unchanged: counting off → no kcal anywhere. No new analytics events.

## Step 1: Base + bug fixes
- **Schema v7** (`AppDatabase.VERSION = 7`, `AutoMigration(6,7)`, additive): 
  - `DayEntryEntity` (`DayEntryDb.kt`): `date` PK, `note ''`, `tags ''` ('|'-separated), `sleepHours REAL?`, `steps INT?`, `updatedAt`.
  - `HabitEntity` + `HabitLogEntity` (`HabitDb.kt`): habit = syncId, name, emoji, color, days, target 1–10, position, createdOn, archivedOn?; log PK (habitId, date), count, FK cascade.
  - `users.glassMl` default 250. Partial updates `UserDao.setWaterPrefs`, `setGoals` (no stale whole-row writes).
  - Commit `7.json`; `MigrationTest.migrate6To7` + extend `migrateAllThroughRoom`.
- `Decimals.kt` (clean: one separator, ',' → '.'; parse) in every field above.
- `Snacks.kt`: global glass snackbar with Undo, hosted once over the NavHost in `HealthifyNavGraph`; actions run on `appScope` so they outlive the screen.
- `AppForeground.kt` (ActivityLifecycleCallbacks count), used by rest alarm, lock, sound.
- `Weeks.kt`: locale first day of week; replaces 4 `DayOfWeek.MONDAY` uses.
- `WheelPicker`: `rememberUpdatedState`; `TimeStepper` gets a real 12-hour mode (1–12 + AM/PM).
- Tabs: Back → Home, re-tap active tab → scroll to top. Splash min 700 → 300 ms, 0 for deep links. Profile state from flows (spinner only first time). `timeOfDay` as state. Home refreshes Health Connect every 2 min while resumed and back-fills the last 2 days' check-ins (re-score + sync on change). Unknown shows "—". HC card gets "Not now" (30 days).
- `.gitignore`: `/app/release`.
- Tests: `DecimalsTest`, `WeeksTest`, migration.

## Step 2: Sound
- `tools/make-sounds.mjs` (Node, no deps) synthesises everything: no samples, no licences. Kalimba/marimba + water-drop + leaf-rustle palette in C pentatonic with a light reverb; ffmpeg → mono OGG in `res/raw/sfx_*.ogg` (~150 KB total). Script prints peak/duration; spectrograms checked. **I can't hear them: I'll send you one preview file before building on it.**
- `Sounds.kt`: `enum Sfx`, SoundPool, `USAGE_ASSISTANCE_SONIFICATION` (silent when the phone is silent), load on first activity, `play(sfx, rate)`.
- Where: water +1 (drop, pitch rises toward the goal) / −1, goal reached chime, meal/activity saved, habit ticked (pitch climbs), check-in steps (climb the scale) and choices, celebration (chime as the ring lands; leaf rustle on new frond/species; flourish on milestone), tapping the fern (rustle + wiggle), undo, workout set tick, record, finish; 3-2-1/go/rest-over replace `ToneGenerator` in `CuePlayer`. No sound on navigation, scrolling, toggles, widget. Step/choice sounds skipped under TalkBack.
- Profile → Settings: "Sound effects" (default on) and separate "Workout timer sounds". Debug: sound board.

## Step 3: Check-in
- `CheckInForm.kt`: answers + step in `rememberSaveable`; pure `CheckInFlow` (question list, next/back, return-to-summary). X or Back keeps an in-memory draft for that day; reopening resumes. Rotating on the celebration just finishes.
- Auto-advance (~0.4 s) after mood, food, rating; off under TalkBack. 
- Editing opens on the summary; tapping a tile edits that answer and returns. Saving an edit shows a snackbar with the new score, not the full celebration.
- New optional step "What shaped your day?": tag chips (`Tags.kt`: ~18 built-ins, emoji ≤ 11, no cycle tags; custom tags ≤ 20 chars, learned from past entries) + note ≤ 500 chars, "Stays on this phone". 
- Past-day edit: `WellnessDay.checkInDay` gains `hasRow`; wording today/yesterday/weekday; HC only for the last 2 days, else stored values editable.
- Summary: habit chips to tick. Steps: `ImeAction.Done` + quarter-goal chips. Sleep: −/+ buttons, prefilled from what was typed that morning.
- Tests: `CheckInFlowTest`, `WellnessDayTest` additions, `TagsTest`.

## Step 4: Home and water
- Ring legend taps: Water → sheet; Steps/Sleep unknown → add by hand or connect; known → Move / day page. Tap the rings → score breakdown sheet (`HealthScore.parts`, one action per part).
- `WaterSheet.kt`: +1/+2/+3 with volumes, today's log with times (remove any, Undo), glass size (ml or oz), daily goal. Long-press the water tile opens it. `Units.formatVolume`. Volume line in the check-in too.
- Manual sleep/steps any time (`LogRepository.setManual`, mirrors into an existing check-in + re-score, like water does).
- Resume pill while a workout is open. Tap the date → today's day page. `FernSheet` explains freezes.
- Meal dialog on Home: your 3 usual meals for this slot (one tap logs), "Search or scan a food". Every log gets a snackbar with Undo.

## Step 5: Food
- Log again: distinct recent meals (`MealDao.recentDistinctFlow`) with last amount and quality; "+" logs at once, row opens the amount sheet prefilled (`FoodAmountDialog` gains initial grams/quality).
- Empty slot: "Same as yesterday · Oatmeal +1" (last day within 14 that has the slot). "Log it" returns; "Log & add more" stays.
- Saved foods search as you type (local only; Open Food Facts still on submit). Digits-only query → barcode lookup. Custom foods: macros (when counting), edit, delete.
- Day switcher goes back a year, tap label for a calendar; water row per day; meal time editable, past days get the slot's usual time (`WellnessDay.instantOn`). Slot kcal subtotal when counting. Undo on delete.
- Tests: copy/time maths; instrumented: distinct query.

## Step 6: Reminders
- Notifications: title = emoji + label; **Snooze 15 min** (check-in 1 h); shared id for water so they replace each other; cleared on check-in / goal reached (`NotificationScheduler.notifId`, `LogRepository` onChanged hook).
- **Pause all**: rest of today, 3 days, 1 week (prefs; also the streak heads-up).
- "Several times a day" in the editor (from, to, every N); identical rows shown as one expandable card. Undo on delete. "Late or missing?" row → battery settings.
- `ReminderActions.kt` receiver. Tests: `ReminderTimesTest` (builder, grouping, pause).

## Step 7: Habits
- `HabitRepository.kt`, pure `HabitMath.kt` (scheduled, done, streak, best, 30-day rate), `HabitsUi.kt` (Home card: emoji, 7 dots, tick; count ring when target > 1), `HabitScreens.kt` (editor with templates, color, days, target, reminder time; detail with month grid, stats, archive/delete). Up to 12 active. Dismissible "Build a habit" card when empty.
- Habit reminder = `ReminderEntity(kind = "habit:<syncId>")`: fires only on scheduled, undone days, with a **Done** action; removed with the habit. Name/category locked in Reminders, time editable.
- Tests: `HabitMathTest`; instrumented `HabitRepositoryTest` (toggle, cascade, reminder link).

## Step 8: History and journal
- `HistoryRepository.kt` + DAO range flows (water by day, meals by day, finished workouts, entries, habit logs).
- **Day page** `day/{date}` (`DayDetailScreen.kt`): score, answers (Edit check-in), note + tags, water ±, sleep/steps, meals, activities, habits, frost/missed state, prev/next. Reached from Home date, fern week dots, mood strip, recent rows, best day, calendar, year pixels.
- **Insights ranges** Week (today's cards, now tappable) · Month (`MonthGrid` heatmap by score or mood, mood mix, top tags, stats) · Year (year in pixels, monthly averages, totals). Trend chart → shared `Charts.kt` line chart, tap a point for its value.
- **Patterns** (`Patterns.kt`, pure): last 90 days, outcome = mood (not score, which contains the inputs). Factors: sleep/steps/water goal, activity, tags, habits. ≥ 14 days, ≥ 5 per side, Δ ≥ 0.3, top 5. "A pattern, not proof."
- **Journal** screen: notes newest first, search, tag filter.
- Tests: `CalendarMathTest`, `PatternsTest`, `InsightsMathTest` additions.

## Step 9: Move and workouts
- Day switcher on activities; start time editable; dialog remembers last activity + minutes; week arrows, tap a bar to open that day; weekly goal editable (Move settings, default 150). Undo on delete.
- **Workout history** (`workouts` route): by month, type filter, totals. Summary: notes, "Do it again", "Save as routine". Routine tiles: last done. Library: recently used first, how-to in pick mode. Exercise page: progress chart.
- Player: reorder, replace, rest length per exercise. `RestTimer` (process-wide) survives leaving the player; `RestAlarm` posts "Rest over · next: …" only when the app is in the background (existing exact-alarm permission, new channel `healthify_workout`).
- Tests: `RestTimerTest`, plan replace/reorder in `WorkoutTest`.

## Step 10: Widget, tile, shortcuts
- `widget/`: `FernWidgetProvider` (plain RemoteViews, no Glance), `WidgetModel` (pure), `WidgetRenderer` (`ArtRenderer.fern` + streak, water, habits, Check in/Done), small 2×2 and wide 4×2, size map on API 31+. `WidgetUpdater.request()` after water, check-in, habit, streak-cache changes, boot/time change, and an inexact alarm at 04:00/12:00/18:00 (only while a widget exists). "+1" → `QuickLogReceiver` (`LogSource.WIDGET`), Check in → `DeepLinks`.
- `WaterTileService`: Quick Settings "+1 glass" with "3 of 8". `QuickWaterActivity` (NoDisplay): the launcher "+1 glass" no longer opens the app. New shortcut "Log meal" (`Dest.MEAL_ADD`, appended so request codes stay stable).
- Profile → Settings: "Add widget" (`requestPinAppWidget`), "Add tile" (API 33+).
- Tests: `WidgetModelTest`.

## Step 11: App lock and settings
- `AppLock.kt` (pure policy) + `LockActivity`: system screen-lock prompt via `KeyguardManager.createConfirmDeviceCredentialIntent` (fingerprint where enrolled, else PIN; no permission). A separate activity covers dialogs and keeps nav state; root overlay and `GlassDialog` hide content until unlocked. Locks on cold start and after 1/5/15 min away (scanner and permission sheets don't trip it). Turning it on or off asks for the lock; no screen lock on the phone → explains and stays off. Recents hidden: `setRecentsScreenshotEnabled(false)` on 33+, `FLAG_SECURE` below.
- Profile: Settings card (sounds, reduce motion, lock, glass size, widget, tile), focus chips editable, goal and body cards tappable.
- Tests: `AppLockPolicyTest`.

## Step 12: Pots (first to cut)
Ties the new features to the fern: `FernPot` in `FernModel.kt` (classic, terracotta: 30 habit ticks, stoneware: 10 notes, mossy: 25 activities, moon: 14 nights at sleep goal), drawn in `FernPainter.drawPot`, picked in `FernSheet`, stored in `Appearance.pot`. Milestones only.

## Step 13: Release
- "What's new" dialog once for updaters (not new installs). 
- Docs: `ROADMAP.md` (1.5.0 live; new order; share/year + backup → 1.7.0), README, `PRIVACY_POLICY.md` + `docs/privacy/index.html` (on-device journal/habits, widget, lock), `STORE_LISTING.md` (≤ 4000 chars), `PLAY_CONSOLE.md` §6 (exact alarms also end a rest timer) + §19 checklist, `CLAUDE.md`. Memory: 1.5.0 live, 1.6.0 picks.
- versionCode 25 / "1.6.0". Owner signs and uploads.

**Reuse:** `GlassCard`, `GlassDialog`, `ConfirmDialog`, `GlassChip`, `IconOrb`, `ChoiceTile`, `TimeStepper`, `DayChips`, `IconGrid`, `rememberCountUp/Sweep/Breath`, `ConfettiBurst`, `staggeredEnter`, `ArtRenderer`, `DeepLinks`, `QuickLogReceiver`, `LogRepository.changeWater` (only way to write water), `Portion.mealFrom/rescale`, `HealthScore.parts/of`, `InsightsMath.window`.

**Commits:** one per finished step on `main`, DeltaPKR only, no Claude trailer; push to `main` once, after Step 13 passes. Each step builds and passes tests, so you can stop anywhere.
**Cut order if long:** pots → exercise chart → year view → reminder grouping → journal search.

## Verification
Each step (`JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`): `./gradlew :app:testDebugUnitTest :app:assembleDebug`, then drive it on the `healthify35` emulator with adb screenshots.
End:
1. `:app:connectedDebugAndroidTest`; `:app:bundleRelease` (R8 + raw resources survive); permissions in the packaged manifest identical to 1.5.0; `NoOldNameTest`.
2. Upgrade with data: debug builds of f54c84f (1.5.0) and 419c09c (1.4.2) from a worktree → `adb install -r` 1.6.0: streak, fern, reminders, meals intact; What's new once.
3. Check-in: rotate on every step, kill the process mid-way, X and resume, edit today / last week, late check-in, TalkBack (no auto-advance).
4. Locale `de-DE` and `hy-AM`: decimals in profile, body, food, weights; 12 h and 24 h wheels.
5. Reminders: fire, snooze, Done, pause, water replaces itself, cleared on check-in.
6. Time travel (Profile → Debug): widget, habits and greeting roll at 04:00; habit schedule days; freezes on the calendar.
7. Widget pin, +1, check-in, resize, reboot; tile +1; shortcut without opening the app.
8. Lock with `locksettings set-pin`: cold start, 1 min away, open dialog, deep link, rotation, PIN removed.
9. Sound: `dumpsys media.audio_flinger` shows playback; silent mode mutes; switches work; workout cues independent.
10. Calories off → no kcal on any new screen; font scale 200%; reduced motion.
Can't check here: how the sounds feel (your ears), real Health Connect data, API 26 device, OEM battery killers.
