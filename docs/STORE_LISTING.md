# Fernday — Store listing copy

All text below is ready to paste into Play Console → **Main store listing**.
Character counts include the limit Play enforces.

---

## App name
**Fernday: Daily Wellness**
(23 / 30)

> **Never use "Healthify" anywhere users or reviewers see it** — title,
> descriptions, release notes, graphics, screenshots, in-app text. Google
> rejected 1.4.1 on 2026-10-05 under the **Impersonation** policy: since
> Dec 2023 HealthifyMe's app (10M+ downloads, same features) is called
> "Healthify". The app was renamed Fernday in 1.4.2; only the package id
> `com.DeltaPKR.Healthify` (which Play can't change) and the GitHub Pages
> URLs keep the old word. See `PLAY_CONSOLE.md` §17.

## Short description (≤ 80 chars)
**Daily check-ins, habits, a journal, meals and workouts, with a fern that grows.**
(79 / 80)

### Alternates
- `Wellness check-ins, meals, workouts, steps and sleep, with reminders that stick.` (80, 1.5.0)
- `Log water, meals and workouts. Check in daily. See steps, sleep and your trend.` (79)
- `Daily check-ins, mood + sleep tracking, smart reminders. Built for routine.` (75)
- `Track mood, sleep, water, steps. Build a streak that rewards consistency.` (72)
- `A simple daily wellness tracker. Mood, sleep, water, steps, and streaks.` (71)

---

## Full description (≤ 4000 chars)

```
Fernday is a calm, private wellness tracker, not a social network and not
a leaderboard. Log your day as it happens, check in each evening, and
watch your own fern grow with you.

WHAT YOU GET

• A fern that grows with you
  Every check-in grows your own fern, shaped by your days, with species
  and pots to earn. Miss a few days and it droops. It never dies.

• Daily check-in
  Mood, water, food, sleep and a rating of the day in under a minute,
  turned into a 0–100 wellness score. Add tags and a line if you like.

• Every day has a page
  Look back at any day: score, note, water, sleep, steps, meals,
  activities and habits. Fix what you forgot.

• Habits
  Your own small daily checklist, on the days you choose, with a reminder
  you can tick straight from the notification.

• Insights and journal
  Your trend, a month as a calendar of scores or moods, a year in pixels,
  and what tends to go with your better days. Find any note again in the
  journal.

• Log as you go
  Water in one tap: in the app, from a reminder, the home-screen widget
  or a Quick Settings tile. Meals and activities for any day.

• Food
  Log meals by slot, log your usual ones again in one tap, search Open
  Food Facts or scan a barcode. Calorie counting is optional and off by
  default.

• Workouts
  Ready-made routines or your own, 870+ exercises with how-to steps,
  offline. The player saves each set as you tick it, keeps the rest timer
  running when you leave it, marks personal records and charts progress.

• Health Connect
  Steps and sleep (optional, each granted separately) feed your score.
  Optionally save your workouts there too.

• Reminders that stick
  At the minute you set, with snooze, a pause for days off, and an evening
  heads-up before a streak ends.

• Streaks that forgive
  A day runs until 4 AM, a missed check-in can be made up until noon, and
  every 7 days in a row earns a streak freeze.

• Yours to set up
  An optional app lock with your phone's own screen lock, gentle sounds
  you can turn off, and calmer motion.

PRIVACY THAT MATCHES THE MARKETING

• No ads. No data sold to anyone.
• Notes, tags and habits never leave your phone.
• Health Connect readings stay on your device; only daily summaries
  (e.g. "12 345 steps") go to a one-way copy under an anonymous ID.
• Anonymous usage and crash reports, which you can turn off.
• Food searches and barcodes go to Open Food Facts, nothing else with them.
• No account, email or phone number needed.
• Request full data deletion any time at deltapkr.developer@gmail.com.

PERMISSIONS WE ASK FOR

• Notifications, exact alarms and boot completed: reminders and the rest
  timer at the minute you set, also after a reboot.
• Health Connect: reads Steps and Sleep only; saves workouts only if you
  turn that on. No heart rate, distance, calories or location.

WE NEVER ASK FOR

Location, camera (barcodes are scanned inside Google Play services),
microphone, SMS, call logs, contacts, calendar or files.

Android 8.0 or higher. Fernday is not a medical device and does not
diagnose, treat or prevent any condition. Calorie targets are estimates,
not medical advice.

Built by DeltaPKR. Feedback: deltapkr.developer@gmail.com
```

(3207 / 4000 chars, counted with newlines)

> Up to 1.4.0 this said a reinstall or new phone gets your history back.
> It doesn't: Firestore sync is push-only, with no restore. Don't claim it
> until restore ships.

---

## Release notes, 1.6.0 (≤ 500 chars)

```
<en-US>
• Every day has its own page: look back, add a note, fix what you forgot
• Month and year views in Insights, and a journal for your notes
• Habits: your own small daily checklist
• A home-screen widget, a Quick Settings tile and new pots for your fern
• App lock, gentle sounds, and a rest timer that keeps going
• Many small fixes
</en-US>
```
(331 / 500 chars inside the tags)

---

## App category
**Primary:** Health & Fitness
**Tags (up to 5):** wellness tracker, mood, sleep, water reminder, daily check-in

---

## Contact details
- **Email (required, public):** deltapkr.developer@gmail.com
- **Phone:** (leave blank — optional)
- **Website:** leave blank. The only site is the privacy page, whose URL
  still contains the old name; the privacy policy has its own field.

---

## External marketing
- **Allow Google to promote the app outside of Google Play?** Your call. Most indie apps say **Yes**.

---

## Visual assets — what Play requires

| Asset             | Spec                                   | File                                                 |
|-------------------|----------------------------------------|------------------------------------------------------|
| App icon          | 512 × 512 PNG, ≤ 1 MB                  | `docs/store-assets/icon-512.png`                     |
| Feature graphic   | 1024 × 500 PNG/JPEG                    | `docs/store-assets/feature-1024x500.png`             |
| Phone screenshots | 2–8, 9:16, 320–3840 px on the long side | `docs/store-assets/screenshots/01_score.png` … `08_insights.png`, in that order |
| Tablet, TV, Wear  | Skip (phone-first app)                 |                                                      |

How they were made, and the rules they follow (no other brands, demo
data only, never the old name): `docs/ASSETS.md`.

---

## Pre-launch checklist

- [ ] Privacy Policy published at `https://deltapkr.github.io/Healthify/privacy/` (or update manifest line 57 to the real URL).
- [ ] AAB uploaded to **Internal testing** track and verified on a personal device.
- [ ] Health apps declaration completed and Health Connect demo video
      uploaded — Policy → App content → **Health apps** (see
      `PLAY_CONSOLE.md` §7).
- [ ] Data Safety form submitted (see `PLAY_CONSOLE.md` §5).
- [ ] Permissions Declaration submitted for `USE_EXACT_ALARM` (see `PLAY_CONSOLE.md` §6).
- [ ] Content rating questionnaire completed.
- [ ] App icon (512×512 PNG) uploaded.
- [ ] Feature graphic (1024×500) uploaded.
- [ ] ≥ 2 phone screenshots uploaded.
- [ ] Short + full description pasted from this file.
- [ ] Upload-key SHA-1 added to Firebase project settings.
- [ ] Closed testing run for ≥14 days (required for first personal-account apps).
- [ ] Production rollout requested.
