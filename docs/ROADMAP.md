# Fernday growth roadmap — fix the loop, grow the fern

## Status

- **1.5.0 (24)** — live on Google Play. Implemented 2026-11-03. JVM tests pass (132); instrumented tests pass on the API 35 emulator (20). Checked on the emulator 2026-11-03: upgrade over a 1.4.2 install (streak and check-in kept, fern intro, old goals → focus, check-in reminder tagged and editable, no prompts), time travel (yesterday until noon, 3-day milestone, broken streak + comeback), notification and shortcut deep links (cold start too; an open workout survives), streak heads-up, restored prefs, `onboarding_complete` in logcat. Fixed during those checks: bird's-nest leaves not drawn (NaN strap width), shortcuts lost on a cold start, late check-in questions saying "today", heads-up fern invisible on light shades. Not checked on a device: freezes and frost (JVM-tested only), a real `bmgr` restore, API 26, Firebase DebugView. Owner tasks in `PLAY_CONSOLE.md` §18. Cut from the plan: the fern thumbnail on Insights (Insights keeps the badge).
- **1.6.0 (25) Everyday** — implemented 2026-12-02, ready for the owner to sign. The owner picked a different 1.6.0 than planned below: quality-of-life fixes, sound effects, a page for every day with month/year Insights, patterns and a journal, custom habits, a home-screen widget + Quick Settings tile + quicker shortcuts, an app lock and fern pots. Plan and decisions: `docs/PLAN_1.6.0.md`; release checklist: `PLAY_CONSOLE.md` §19. That pulls the widget, Insights ranges, day detail, correlations ("patterns"), workout history and pots forward from 1.7.0. JVM tests 249, instrumented 34, all passing. Checked on the API 35 emulator 2026-12-02: minified release build (screens, sounds, Move settings), permissions identical to 1.5.0, upgrade in place from a 1.5.0 release build and from 1.4.2 (schema v5/v6 → v7, history, streak, fern and reminders kept, fern intro then "What's new", each once), fresh install (no "What's new"), the 04:00 rollover and noon grace on the widget, silent mode, 200 % font, German locale, app lock, widget, tile and shortcuts. **Found and fixed: release builds since 1.4.1 crash when Move settings or a workout summary's Health Connect offer opens** (lifecycle-compose's reflective lookup stripped by R8; guarded by `ReleaseSafetyTest`). Not checked: how the sounds feel, real Health Connect data, API 26, OEM battery savers.
- 1.7.0, 1.8.0 — not started. Next: share cards + weekly recap + year in review, and backup export/import (moved from 1.6.0 and 1.7.0); then January.

## Context

Goal: make Fernday great and worth sharing. Audit 2026-11-02 (code, docs, git): polished aurora-glass UI, score + rings, 1-min check-in, water/meal/workout logs, Open Food Facts + barcode, 876 exercises, workout player with PRs, Health Connect read/write, exact reminders with "+1 glass". **1.4.2 is live in production.** Idle since 2026-10-05.

**What's missing (why it can't stick or spread):**
1. **Daily loop leaks.** Check-in unlocks at 18:00 (`AppRepository.CHECKIN_RESET_HOUR`) but streak/rings use calendar dates (`StreakManager.kt:35`). After an evening check-in the streak survives only 18:00–23:59 next day; 00:30 resets to 1 (store listing claims the opposite). Home shows "Checked in for today" + "check in to complete it" together. Missed streak shows stale number, then silent reset. No freeze/grace. STREAK channel promises alerts that don't exist.
2. **Notifications set up cold.** 8 reminders seeded silently; unprimed permission prompt then HC dialog; every tap opens Home; check-in time locked; restored phones never seed reminders (`healthify_prefs` restored, DB not).
3. **Broken promises.** Onboarding promises tailoring, uses nothing, uploads health conditions (`FirebaseSync.kt:170`). False tip "You slept under 6 hours" without HC. "Cloud sync: Active" but no restore.
4. **Nothing leaves the app.** No share, widget, shortcuts, deep links, review prompt.
5. **No weekly reason to return.** Insights = last 7 *entries* labelled "7-DAY AVG"; no recap, day detail, workout history.
6. **No character.** Leaf on onboarding vs heart logo.
7. **Blind.** Firebase Analytics, zero custom events (Data safety declares one that doesn't exist).

**Owner decisions (2026-11-02):** stays *not a social network*; **fern companion is core**; **free for now**; 1.4.2 live → next is 1.5.0 (24) over real users.

**Strategy:** plug leaks → give people something worth showing → ride December (year in review) and January (peak install month) → widen reach. Viral loops that fit calm + private: user-initiated **share cards** (no account, no Data-safety change), **unique fern** (seeded per install, shaped by your history → "my fern at day 100" posts), **year-in-review story**, **home-screen widget** (later), **in-app review** at happy moments.

## Releases

| Release | Upload | Contents | Play impact |
|---|---|---|---|
| **1.5.0 (24) Trust + Fern** | ~Nov 16 | Wellness-day model (04:00 rollover), derived streak + grace + freezes + at-risk alert + comeback, **fern v1** (Home, celebration, onboarding), deep links + shortcuts, notification rework, onboarding v2 (conditions dropped + purged), truthful copy, analytics + opt-out, Insights true 7-day windows | **All declaration changes here:** Data safety (conditions out of Health info; App interactions real + optional), Health apps declaration text + re-recorded demo video, privacy policy, listing. Schema v6. No new permissions. |
| **1.6.0 (25) Everyday** (done) | Dec 2026 | QoL pass, sound, day pages, month/year Insights, patterns, journal, habits, widget + tile + shortcuts, app lock, pots (`docs/PLAN_1.6.0.md`) | Privacy policy + listing only. No new permissions or dependencies. Schema v7. |
| **1.7.0 (26) Share + keep it** | next | Share cards (FileProvider), weekly recap, Year in review (reuses the year-in-pixels and `HistoryMath`), in-app review, backup export/import + CSV | No Data-safety change. Dep: `com.google.android.play:review:2.0.2` (Java). |
| **1.8.0 (27) January** | mid-Jan | Solo "reset" challenges (schema v7), string extraction + translations (revive RU/HY from branch `claude/ecstatic-gould-480cef`), winter species | Listing translations |

**Cut order if late.** 1.5.0: species gallery (keep Boston + unlock logic) → shortcuts → onboarding HC step. Analytics toggle never slips (must ship with events). 1.6.0: month-variant polish. 1.7.0: correlations → CSV.

## Step 0 (done 2026-11-02)
- Copy this plan to `docs/ROADMAP.md` (plans in `~/.claude/plans` get auto-cleaned — the old roadmap was lost that way); fix `CLAUDE.md:43` pointer.
- Save memory: product decisions (not social, fern core, free; existing unlocks never move behind payment).

## Core design 1 — Wellness day (`app/src/main/kotlin/WellnessDay.kt`, pkg `com.healthify.app.time`, pure)

Day D = D 04:00 → D+1 04:00 local wall clock. `dayOf(t, zone) = LocalDateTime.ofInstant(t, zone).minusHours(4).toLocalDate()`.

```kotlin
object WellnessDay {
    const val ROLLOVER_HOUR = 4; const val GRACE_UNTIL_HOUR = 12; const val SLEEP_ANCHOR_HOUR = 18
    fun dayOf(at: Instant, zone: ZoneId): LocalDate
    fun start(day: LocalDate, zone: ZoneId): Instant            // DST gap resolves forward
    fun end(day: LocalDate, zone: ZoneId): Instant
    fun stepsWindow(day: LocalDate, zone: ZoneId, now: Instant) // [start(day), min(end(day), now)]
    fun sleepWindow(day: LocalDate, zone: ZoneId, now: Instant) // [(day-1) 18:00, min(day 18:00, now)]
    fun graceOpen(today: LocalDate, zone: ZoneId, now: Instant): Boolean // now < today 12:00
    fun nextAt(now: Instant, zone: ZoneId, hour: Int, minute: Int, dow: DayOfWeek? = null): Instant
}
```

- `DayClock.kt` = only reader of `Instant.now()`/`ZoneId.systemDefault()`; debug-only `testOffsetMs` for time travel.
- **Check-in available whenever today has no row**; second check-in same day = edit (prefilled, same PK, no re-fired milestones). Delete `CHECKIN_RESET_HOUR`, `checkInCooldownStatus`, `currentWindowStartMs`, `getCheckInForCurrentWindow(Flow)` (`AppRepository.kt:22,46-65,115-125`) and `CooldownScreen` (`CheckInScreen.kt:1069`).
- **Grace:** yesterday checkable 04:00–12:00 if it has no row (saves `date = yesterday`; water via `LogRepository.changeWater(..., date = yesterday)`).
- Replace direct `LocalDate.now()`: `StreakManager.kt:35`, `InsightsScreen.kt:85,165,556`, `DashboardScreen.kt:465,817`, `AppRepository.kt:73`, `HealthConnectManager.kt:137,166`.
- Edge cases: DST via wall clock + `LocalDate` diffs; zone re-read every call; dates after today ignored (clock back, westward travel); eastward skip covered by grace/freezes; first open of 1.5.0 between 00:00–04:00 treats calendar-dated row as future until 04:00 (rare, accepted).

## Core design 2 — Streak engine (derived, no counters to corrupt)

Rules: streak = check-in days in current unbroken run. Freeze earned at every multiple of 7 (max 2); bridges 1–2 missed days automatically, spent when the gap closes (provisional while open; opening the app never spends one). Bridged days keep the run, don't add to count. Yesterday isn't a gap until grace closes.

- New `StreakMath.kt` (pure): `replay(StreakHistory(checkIns, seed, storedLongest), today, graceOpen) → StreakState(current, longest, status: DONE_TODAY|PENDING|GRACE|BROKEN|NONE, freezes, bridged, graceDay, lostStreak, lostOn)`; `isMilestone` {3,7,14,21,30,60,90,100,365}.
- New `StreakRepository.kt` (lazy on `HealthifyApp`) replaces `StreakManager.kt`: `snapshots(): Flow<StreakSnapshot>` (check-ins + user + finished-workout count + `todayIsoFlow`, computed on `Dispatchers.Default`, also yields `FernState`); `refreshCache()` writes `users.currentStreak/longestStreak/lastStreakDate` only on change (keeps the loop fix from `StreakManager.kt:86-113`), pushes Firestore, logs `freeze_used`.
- `HealthScore.isHealthyDay(ci, user)` replaces hardcoded `StreakCriteria` (user's own goals).

**Migrating 1.4.2 users** — `Migration5To6Spec.onPostMigrate`: copy `lastStreakDate/currentStreak` into `streakSeedDate/streakSeedCount`; `conditions = ''`; mark lowest-id "Daily Check-in" reminder `kind='checkin'`. Seed grants `min(2, count/7)` freezes.

| 1.4.2 user | After 1.5.0 |
|---|---|
| Checked in today/yesterday | Unchanged (`max(stored, derived)`); can now check in any hour |
| Missed 1–2 days, streak ≥ 7 | Bridged by retroactive freezes — alive |
| Missed yesterday, opens before noon | "Check in for yesterday" saves it |
| **Already broken (3+ missed)** | **Shows 0 + "Your N-day streak ended on <date>", best kept — replaces 1.4.2's stale number. Only visible regression; intentional.** |

**Restored-prefs fix (safe for existing installs):** exclude `healthify_prefs.xml` in `backup_rules.xml` + both sections of `data_extraction_rules.xml`; new `InstallState.reconcileRestoredPrefs()` first in `HealthifyApp.onCreate`, acts only if `healthify.db` doesn't exist yet, clears DB-coupled keys (`default_reminders_seeded`, `checkin_reminder_id`, `notif_perm_asked`, `hc_perms_asked`, `health_score_version`, `legacy_units_repair_done`, `units_review_pending`, `hc_pending_deletes`, `db_snapshot_version_code`), keeps `channel_settings_rev`. Check-in reminder identity moves to `reminders.kind` (+ one-time backfill from the prefs id).

## Core design 3 — Fern companion (`com.healthify.app.fern`)

**State (`FernModel.kt`, pure):** `FernState(stage, fronds, fullness, vigor, mood, frost, reviving, growing, species, unlocked, nextUnlock, toNextStage, seed)`.
- **Stage** from lifetime check-ins, never shrinks: Spore 0 · Sprout 1 · Seedling 3 · Young 7 · Leafy 14 · Lush 30 · Grand 60 · Majestic 100 · Ancient 200 · Evergreen 365 (fronds 0,1,2,3,5,7,9,11,13,15).
- **Fullness** = 0.8 + 0.2 × (check-ins last 28 days / 28).
- **Vigor/droop:** today 1.0 THRIVING · pending 0.9 (0.82 after 18:00) THIRSTY · grace/2 days 0.7 · 3 days 0.55 · 4–6 days 0.45 · 7+ 0.35 RESTING floor. Never dies; copy never says "dying". Color drifts olive, never brown.
- **frost** = yesterday bridged by a freeze, today not done (check-in melts it). **reviving** = back after ≥3 days or BROKEN. **growing** = crossed a stage today.
- **seed** = random Long stored in `users.appearance` JSON on first use (unique per install, survives backup import); fallback epoch day of first check-in.

**Species (milestone unlocks, free, derived — no schema):** Boston (default) · Maidenhair (best streak ≥ 7) · Bird's-nest (30 check-ins) · Lady fern (best ≥ 21) · Staghorn (10 finished workouts) · Japanese painted (20 healthy days) · Silver fern (best ≥ 60) · Tree fern (365 check-ins or best ≥ 100). Pots in 1.7.0.

**Rendering:** `FernSkeleton.kt` (pure, seeded geometry per species: frond angle/length/curve/droop, leaflets) → `FernPainter.kt` `DrawScope.drawFern(skeleton, style, sway, revive, unfurl)` (one Path per frond, cached in `drawWithCache`; sway read in draw phase; reduced motion = static). **Bitmaps** (share/widget/notification icon) via `ArtRenderer.render(w,h){...}` = `CanvasDrawScope().draw(Density(1f), Ltr, Canvas(ImageBitmap(w,h)), size)` — public since Compose 1.0, no window, any thread, API 26; text via `TextMeasurer(createFontFamilyResolver(ctx), …)` + `jakartaFamily` (`Theme.kt:110`). (Picture capture needs on-screen layout; offscreen ComposeView needs a window — both rejected.)

**Where it lives:** `FernCard` replaces `StreakCard` (`DashboardScreen.kt:750`): fern, streak, status line, freezes, BEST, `WeekChain` with frost rings + grace pulse, "Check in for yesterday · until 12:00" CTA; tap → `FernSheet` (GlassDialog: stage progress, species grid, choose → `users.appearance` via partial UPDATE). Celebration: fern replaces `FlameBadge` (`CelebrationScreen.kt:279`), frond unfurl/perk-up, chips "+1 streak freeze", "New species", comeback line. Onboarding welcome: Spore fern. Insights: thumbnail. One-time "Meet your fern, grown from your N check-ins" for upgraders. TalkBack: one merged node ("Your fern: Lush, thriving. 12-day streak, 1 freeze.").

**Paid-tier-ready:** `Cosmetic(id, kind, unlock: Unlock)`, `sealed interface Unlock { Milestone; Entitlement(feature) }` — only `Milestone` used. CLAUDE.md rule: existing unlocks never move behind payment. `Entitlements.has` unchanged.

## 1.5.0 — ordered steps

1. **Version + day model.** versionCode 24 / "1.5.0". `WellnessDay.kt`, rewrite `DayClock.kt`, replace `now()` calls. Test `WellnessDayTest` (03:59/04:00; NY DST 2026-03-08 & 2026-11-01; Kolkata, Chatham; windows; grace 11:59/12:00; `nextAt` across DST).
2. **Schema v6** (`AppDatabase.kt`): `UserEntity` + `streakSeedDate ""`, `streakSeedCount 0`, `appearance ""`; `ReminderEntity` + `kind ""` (`ReminderKind.CHECKIN`). `VERSION = 6`, `AutoMigration(5, 6, Migration5To6Spec)` in `Migrations.kt`. DAO: `CheckInDao.allDates()`, `ReminderDao.findByKind()`, `UserDao.setAppearance()`, `WorkoutDao.finishedCountFlow()`. Commit `app/schemas/.../6.json`. `MigrationTest.migrate5To6` (seed copied, conditions cleared, kind only on lowest id) + extend all-through-Room to v6.
3. **Streak engine.** `StreakMath.kt`, `StreakRepository.kt`; delete `StreakManager.kt` (move `message()`); `HealthScore.isHealthyDay`; `AppRepository`: drop window/cooldown + `seedDefaultReminders`, add `checkInFor(day)`/`hasCheckIn(day)`. Tests: `StreakMathTest` (consecutive, gap, idempotent re-save, freeze bridge without +1, 2-day gap with 2 freezes, too few freezes, grace before/after noon, earn at 7/14 once per day + cap 2, seed honored + no double-earn, longest = max, future dates ignored, travel east/west, lostStreak/lostOn); androidTest `StreakRepositoryTest` (cache written only on change; v5→v6 keeps 40-day streak).
4. **Fern core.** `FernModel.kt`, `FernSkeleton.kt`, `FernPainter.kt`, `ArtRenderer.kt`, `Appearance.kt`, `FernCard.kt`. Reuse `rememberBreath/rememberSweep/rememberCountUp` (`Effects.kt:344-376`), `ConfettiBurst` (409), `GlassDialog` (678). Tests: `FernModelTest`, `FernSkeletonTest` (deterministic, droop monotonic, frond count, finite coords in 0–1, Bird's-nest no leaflets), `AppearanceTest`.
5. **Home / check-in / celebration on the new model.** Dashboard VM collects `streakRepository.snapshots()`; `canCheckIn = todayCheckIn == null`; card = CTA or "Checked in today · Edit". Pure `Tips.pick(stepsKnown, sleepKnown, focus)` (never claims short sleep when unknown); unknown steps/sleep show "—" + Connect/Add. `CheckInScreen(day: String?)`, prefill on edit, HC via `healthConnect.readFor(day)`, `save()` → `refreshCache()`, remove `notifyStreakMilestone` (239-241); `CelebrationData` + `lostStreak, earnedFreeze, newSpecies, grew, revived`. `HealthConnectManager.readFor(day)` with WellnessDay windows; steps via `aggregate(StepsRecord.COUNT_TOTAL)` (dedups phone+watch, same permission). `Routes.CHECK_IN = "checkin?day={day}"`.
6. **Deep links + shortcuts.** New `DeepLinks.kt` (`enum Dest { HOME, CHECK_IN, CHECK_IN_YESTERDAY, FOOD, MOVE, INSIGHTS, REMINDERS, WATER_ADD, WORKOUT_START }`, explicit intent action `com.healthify.app.action.OPEN`, `NavRequests` StateFlow). MainActivity `singleTop`, `onCreate/onNewIntent` → dispatch after onboarding. Notification taps route by kind/category (`NotificationWorker.kt:352-358`, `CLEAR_TOP` not `CLEAR_TASK` so open workouts survive); delete `notifyStreakMilestone` (171-190). `res/xml/shortcuts.xml`: Check in, +1 glass, Workout. Test `DeepLinksTest`.
7. **Notifications.** `HealthifyApp.onCreate`: reconcile prefs first, stop seeding at startup, kind backfill, `StreakAlarm.schedule`, `refreshCache`. New `StreakAlarm.kt` + `StreakAlarmReceiver`: 21:30 via `nextAt`, posts on STREAK only if not checked in, streak ≥ 2, toggle on, notifications allowed; "Check in" action; private visibility. `BootReceiver` + QUICKBOOT intents in manifest. `channel_streak_desc` → "A heads-up when your streak is about to end." `NotificationsScreen`: check-in row time/days editable (label/delete locked), "Smart nudges" section, denied-permission banner → app notification settings. Remove cold prompts (`MainActivity.kt:581-605`); 1.4.2 users without permission get a Home "Turn on reminders" card.
8. **Onboarding v2 + conditions purge.** Steps: Welcome (Spore fern) → Focus chips (water/sleep/move/mood/food/strength → `users.goals`) → Targets → About you (optional) → Reminders (check-in default 20:00, reuse `WheelPicker` `NotificationsScreen.kt:708`; water/move presets from focus) → notification priming (API 33+) → Health Connect (reuse `permissionRationales` `HealthConnectManager.kt:87`). New pure `ReminderSetup.kt` (`plan()` + `apply()` via `NotificationScheduler.schedule`; updates existing check-in row, never duplicates). `FirebaseSync`: drop `conditions` (line 170) + one-time `FieldValue.delete()` retried until success (`conditions_purged`). Profile: conditions section out, goals → Focus chips. Test `ReminderSetupTest`.
9. **Truthful copy.** Profile `CloudSyncRow` (627) → "Cloud copy · one-way (restore not available yet)"; delete-data toast (830) stops showing the old-name URL; Move steps card unknown state; README.
10. **Analytics + opt-out.** `Analytics.kt` sealed events (ints/bools/enum keys only): `onboarding_complete`, `check_in_complete(late, edit, streakBucket)`; defined for later: `share`, `widget_added`, `recap_open`, `freeze_used`, `review_prompt`. Profile "Share anonymous usage & crash reports" switch → `setAnalyticsCollectionEnabled` + Crashlytics. Test `AnalyticsEventTest` (allowlist).
11. **Insights true windows.** Pure `InsightsMath.kt` (last 7 days vs prior 7); labels "avg · last 7 days (n check-ins)". Test `InsightsMathTest`.
12. **Old-name guard.** JVM `NoOldNameTest` scans `res/values*/` + Kotlin string literals for "Healthify" (allowlist: `healthify_prefs`, `healthify.db`, `com.DeltaPKR.Healthify`, GitHub Pages URL, `healthify_*` channel ids).

## 1.7.0 — Share + Recap + Your year (was 1.6.0)
- **Share cards:** `ShareCards.kt` DrawScope templates 1080×1920 (Story) / 1080×1350 (Post): check-in (score, rings, streak, fern), milestone, species unlocked, workout + PRs (kcal only if `countCalories`), weekly recap, year. Reuse `drawRing` (`ActivityRings.kt:91`, refactor). `Sharer.kt`: render on `Dispatchers.Default` → `cacheDir/share/` → FileProvider authority **`com.deltapkr.fernday.files`** (hardcoded so "Healthify" never appears in URIs) → `ACTION_SEND` chooser; prune > 24 h. `SharePreviewDialog` (Story/Post, hide-number toggles). Entry: celebration, FernSheet, workout summary, recap, year last page.
- **Play link:** URL contains `com.DeltaPKR.Healthify` → neutral redirect page `deltapkr.github.io/fernday/` (new repo `DeltaPKR/fernday`, owner creates; also mirrors privacy/delete-data). Without it: text "Made with Fernday, on Google Play", no URL. `ShareTextTest` asserts no "Healthify".
- **Weekly recap:** `StatsRepository.kt` + DAO range queries; pure `RecapMath.kt` (`WeekSummary`; insight needs ≥3 samples/group, outcome = mood or day rating, not score). `RecapScheduler` Sunday 19:00 if week has ≥2 check-ins; channel `healthify_recap`; route `recap/{weekStart}`; Home card Sun 19:00–Mon. Test `RecapMathTest`.
- **Year/Month in review:** pure `YearMath.kt` (days checked in, year-in-pixels, longest streak in year, water/workouts/minutes/PRs, mood counts, best month ≥5 check-ins, fern Jan 1 vs now, species this year); "<30 days" → "Your first N days". `YearInReviewScreen.kt` story pager (progress bars, tap zones, 6 s auto, manual under reduced motion); route `year/{year}`; Home card Dec 1–Jan 15; one notification Dec 8. `YearPixels` reused in 1.7.0. Test `YearMathTest`.
- **In-app review:** `com.google.android.play:review:2.0.2` (no `-ktx`; await via existing `kotlinx-coroutines-play-services:1.8.1`). `ReviewPrompter.kt`: ≥7 days installed, ≥5 check-ins, after milestone ≥7 / species unlock / PR workout; ≤1 per 120 days, ≤3 total; never pre-ask. Verify kotlin-stdlib stays 1.9.x (`dependencyInsight`).

## Keep it (was 1.7.0; widget, Insights, day detail, workout history and pots shipped in 1.6.0, backup moves to 1.7.0)
- **Widget (plain RemoteViews, no Glance — avoids DataStore/protobuf + WorkManager runtime):** `widget/FernWidgetProvider.kt`, `WidgetRenderer.kt` (fern bitmap + streak + water + check-in/done), small + wide layouts (size map API 31+, min-width option 26–30), `fern_widget_info.xml` (`updatePeriodMillis=0`), preview. "+1 glass" via `QuickLogReceiver` (`LogSource.WIDGET`); "Check in" via deep link. `WidgetUpdater.request()` on water change, check-in, streak cache change, new 04:00 `DayRolloverAlarm`, boot/time/zone/update. Pin card via `requestPinAppWidget`.
- **Backup:** export = fresh TRUNCATE-journal DB in cache, `ATTACH` live DB, copy all tables in one transaction (consistent on API 26; `VACUUM INTO` needs 30) → `ACTION_CREATE_DOCUMENT` `Fernday-backup-YYYY-MM-DD.fernday`. Import = `ACTION_OPEN_DOCUMENT` → validate (`integrity_check`, `user_version ≤ VERSION`, identity hash in `BackupFormat.KNOWN_HASHES`, JVM-tested against `app/schemas`) → preview counts → safety copy to `noBackupFilesDir/db_before_import/` → close, replace, clear `health_score_version`, restart. CSV zip (kcal/macros only if counting). Profile "Backup & export" + onboarding "Restore from a backup". androidTest `BackupRoundTripTest` (incl. v5 file).
- **Insights:** Week/Month/Year picker, heatmap, `DayDetailScreen` (`day/{date}`), pure `Correlations.kt` (sleep 7h+ vs mood, steps ≥ goal vs mood, water goal vs day rating, workout days vs mood; ≥5 days/group, ≥14 days data, Δ ≥ 0.3; "in your data", no causal claims), `WorkoutHistoryScreen` (`workouts`, from Move). Test `CorrelationsTest`.

## 1.8.0 — January (brief)
Solo challenges (schema v7 `challenges(id PK, kind, startedOn, completedOn)`, fern charms + share card), extract ~900 hardcoded strings + drop `Locale.US` date formats, RU/HY + top languages + localized listings, winter species. Kotlin 2 toolchain upgrade (unlocks Compose 1.7, Glance 1.2, Firebase BOM 34) = separate project.

## Owner tasks (outward-facing — owner does or explicitly approves)
- 1.5.0: Play Console Data safety + Health apps declaration updates, re-record HC demo video, retire old testing-track bundles that still list removed HC permissions, publish updated privacy page.
- 1.6.0: create `DeltaPKR/fernday` GitHub Pages repo (or approve Claude doing it); new screenshots with fern + card.
- Every release: sign bundle (Claude never handles keystore), upload, test on device.

## Doc/store updates
- **1.5.0:** STORE_LISTING (replace 6 PM claim with 4 AM rollover + yesterday-until-noon + freeze every 7 days; introduce fern; "restore not available yet"); PRIVACY_POLICY.md + `docs/privacy/index.html` (conditions no longer collected + cloud copy deleted; analytics/crash opt-out; HC windows steps 04:00→now, sleep 18:00→18:00); PLAY_CONSOLE (§5, §7, new §18 checklist); README (drop 6 PM, cross-device history, DataStore/Accompanist); CLAUDE.md (API 36, no READ_HEART_RATE, HC 1.1.0, AlarmManager not WorkManager, full Firestore paths, wellness-day + streak rules, DB v6, `reminders.kind`, routes, onboarding creates reminders, cosmetic rule, roadmap → `docs/ROADMAP.md`).
- **1.6.0:** listing (share, recap, year), privacy (user-created share images; review via Play), PLAY_CONSOLE §19 (Data safety unchanged + why).
- **1.7.0:** privacy (self-serve export/import, unencrypted user-held files, widget shows streak/water), listing, README (manual restore exists).

## Verification
Every release (`JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`): `./gradlew :app:testDebugUnitTest`, `:app:connectedDebugAndroidTest` (API 34 emulator; MigrationTest also API 26), `:app:assembleDebug`, `:app:bundleRelease`; merged-manifest permission list identical to 1.4.2; calories off → no kcal anywhere; `NoOldNameTest` green.

1.5.0 manual (emulator):
1. **Upgrade path:** install 1.4.2 debug (commit 419c09c, in a worktree), onboard, check in 2 days, edit reminders → `adb install -r` 1.5.0: streak unchanged, fern intro shows grown fern, no re-onboarding/prompts, check-in reminder time editable.
2. **Time travel (debug offset):** 03:59 = yesterday, 04:00 rolls; 00:30 check-in counts for previous day; missed day → grace card until 12:00; streak ≥7 + one miss → freeze after noon (frost on fern); 3 misses → BROKEN + comeback, best kept; streak alarm posts only when not checked in.
3. **Deep links:** reminder tap opens check-in without killing an open workout; shortcuts work (+1 glass toast).
4. **Restored prefs:** `adb shell bmgr backupnow com.DeltaPKR.Healthify` on 1.4.2 → uninstall → install 1.5.0 → `bmgr restore` before launch → onboarding + priming appear.
5. **No HC:** no "under 6 hours" tip; "—" for steps/sleep.
6. **Analytics:** `adb shell setprop debug.firebase.analytics.app com.DeltaPKR.Healthify` → DebugView shows events; toggle off stops them.

1.6.0: share to Messages + Instagram Stories in both sizes (URI authority has no "Healthify"); recap via debug trigger; year review with seeded full year and <30 days; review flow on internal test track. 1.7.0: widget add/resize/update on API 26 + 34, +1 from widget, 04:00 refresh; export → clear data → restore from onboarding (counts + streak match; v5 file migrates; corrupt file rejected); day detail + correlation thresholds on sparse data.

## Not doing (and why)
Friends/buddies/leaderboards (owner: not social) · billing (owner: free for now) · cloud AI coach (new third party + backend key; on-device correlations instead) · exercise images (APK size or new third-party host) · Glance (deps) · Kotlin 2 upgrade inside this roadmap.
