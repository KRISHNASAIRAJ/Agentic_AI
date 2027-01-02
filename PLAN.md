# Jupiter Connect — Plan

Working plan for the Android BLE companion to the 2026 TVS Jupiter 125
SmartXonnect cluster. This file is the source of truth for what is shipped and
what is deferred.

## Current major-update WIP — read first

**Detailed compaction handoff and task plan:
[`docs/MAJOR_UPDATE_PLAN_2026-12-31.md`](docs/MAJOR_UPDATE_PLAN_2026-12-31.md).**

Branch `stable-b71e4ad-single-green` has commit `87c8f22` pushed and green at
256 tests, plus **uncommitted** work for:

- Google Timeline import (`semanticSegments` / legacy Takeout), cutoff 23 May
  2026 IST, all movement types;
- Find-screen Parked/Covered map toggle, Normal/Intensity red-road rendering,
  finger-only OSMDroid gestures;
- live Jupiter GPS trace recording into SQLite;
- `jc_travel_tracks` / `jc_timeline_imports` cloud sync and gzipped raw Timeline
  backup in private Supabase Storage (`0005_jc_travel.sql`);
- initial travel map overlays and Compose map card.

That WIP has now been wired into `FindScreen`, `MainActivity`, and
`ClusterService`; the known compile failures are fixed. The implementation also
includes the cloud-completeness, navigation, card-ownership, signal, Google-only
traffic, speed-limit and ride-place work below. Migrations `0004`, `0005`, and
`0006` were applied to project `rkmouoglorsnijmemmcd` and verified. The final
local gate (`testDebugUnitTest`, `lintDebug`, `assembleRelease`) is green;
on-device ride/map verification remains pending.

The rider-reported cluster fixes were implemented in this order:

1. **Cloud completeness first:** upload/restore every ride metric (many `Ride`
   fields are local-only today), all settings toggles, parking note/reminder/photo,
   signal movement fields, travel data and raw Timeline; add migration `0006`.
2. **Navigation reliability:** exact sub-50 m countdown/dead reckoning, immediate
   U-turn/next-maneuver reset, non-empty page swapping for long text, no repeated
   blank-frame flicker, bridge watchdog/restore after BLE/notification reposts.
3. **Card ownership:** overspeed alert must not leave the map ETA/distance bar or
   old text visible; incoming calls use the bottom caller card without writing the
   nav text row; cricket gets the correct match label and never overlaps nav.
4. **Movement-aware signals:** free-left uses the straight phase/no left countdown;
   right/left turns use movement-specific models; passed junctions stay hidden and
   do not reappear around 500 m.
5. **Google-only traffic:** parse traffic delay/length/incident data from Google
   Maps notifications/extras (and optionally a read-only accessibility reader);
   do not add third-party traffic providers. Improve OSM static speed-limit
   matching so 40 km/h roads alert at 40.
6. **Ride from/to:** capture and reverse-geocode start/end coordinates, store them
   on `Ride`, and sync them in the ride cloud row.

Final gate remains `:app:testDebugUnitTest :app:lintDebug :app:assembleRelease`,
then commit/push and open the PR (GitHub API auth was returning 401).

## Shipped

- BLE scan/connect to the cluster, foreground service with a 2-second keepalive.
  All BLE work is gated by **Driving mode** (the bike icon under the fuel ring on
  Home, off by default): while off the app never scans, connects or shows a
  persistent notification, so Bluetooth can stay on for earbuds and other
  devices. Foreground promotion only happens for a driving-mode start, which
  also fixes the app closing immediately when Bluetooth is off.
  More → NEARBY device rows are tappable again (the redesigned screen had lost
  the `onConnect` click handler that the old screen had), with on-screen feedback
  for missing Bluetooth permission, Bluetooth being off, Driving mode being off,
  and the live link error. Driving mode is now persisted by the service too — on
  a fresh install the first toggle used to be lost when `onCreate` reset the flow
  from still-empty preferences, leaving every BLE gate closed.
- The last connected bike (MAC + name + timestamp) is mirrored from
  SharedPreferences into an app-private file `files/last_device.txt` on every
  successful link and every device pick. The file is a fallback at startup and
  is cleared by **Forget**. It survives app restarts and updates, not an uninstall.
- Ride history is **restored from `jc_rides`** before uploads and retries while
  the pull returns no rows or fails. Restored rows are marked synced only when
  they win a clash with local data. The Rides tab shows the restore result and
  has a **RESTORE RIDES FROM CLOUD** button for an immediate re-pull, so an
  empty history can be diagnosed (e.g. wrong account vs. genuinely no cloud
  rows). See `docs/INSTALL.md` for the signature-conflict install error.
- `READY TO GO` becomes pending as soon as the warm-up card reaches 100 % and
  is retried until the dash is free — a call holding the row, a brief BLE drop
  or a connection made after warm-up completed no longer loses the day's
  notice. The once-per-IST-day guard is consumed only after a frame actually
  reached the bike, and the text row is cleared even on disconnect. There is
  no manual test button — the notice is automatic only.
- **Offline-first cloud sync:** rides, fuel fills, service records, odometer and
  the parked spot stay fully usable with no internet. A `ConnectivityManager`
  callback pauses every network call while offline (label: `Offline - showing
  cached data`) and resumes garage pull, ride restore, odometer report and app
  state upload as soon as the connection returns. `ACCESS_NETWORK_STATE` and
  `VIBRATE` are declared in the manifest (missing ones crashed the service at
  startup); those calls are guarded too. All REST helpers catch
  transport failures instead of throwing, so going offline can no longer crash
  the app or kill the sync loop.
- Failed uploads are no longer marked synced: a ride stays queued until the
  cloud actually accepts it. Restored cloud rides are only marked synced when
  they win a clash with local data.
- Automatic reconnect with capped backoff (5s / 10s / 20s / 30s). The connected
  device address is persisted, so a killed service or a reboot redials it
  without the user opening the app. Re-enabling driving mode clears the user
  disconnect flag even if Bluetooth is still off, so the adapter-on receiver
  redials the bike. **Forget** now stops the live service too.
- Live telemetry (speed, odo, fuel bars, temperatures, battery, DTE, RPM) and
  turn-by-turn mirroring from any navigation app's notification.
- Ride recording with checkpoints; a brief link drop resumes the same ride
  instead of splitting it into several.
- Fuel logs, cumulative stats, parked location, call/message cards. Incoming
  calls stay on the dash until their notification is removed (answered, rejected
  or ended); chat messages use a 12-second card and never overwrite the
  turn-by-turn direction row. `EXTRA_MESSAGES` is parsed as the `Bundle[]` that
  Android actually delivers (not `MessagingStyle.Message[]`) and the newest
  entry is chosen by timestamp, so two WhatsApp messages in one notification
  show the one just received instead of the older summary text. Reposts with a
  newer message are no longer suppressed by the dedupe key. The Rides monthly
  bars use fuel-odometer deltas
  for past months and, for the current month only, the fuel total plus live
  odometer distance ridden since the last fill — past months are never rewritten.
- When the warm-up state reaches READY with real engine data, the cluster's
  text row shows **READY TO GO** for 10 seconds — no need to check the phone.
  Shown at most once per calendar day
  (IST), it never writes the navigation direction row, and a phone vibration
  still fires at the same moment. The notice sends both `0x4C` (text row) and
  `0x53` (the genuine TVS message ID that opens the dash card), the same pair
  used by the message mirror — sending only `0x4C` did not render.
- Carbon saving is **estimated locally and sent to the dash**: the cluster's
  lifetime ISS idle-seconds counter first, then distance + fuel economy, sent
  as byte 10 of the `0x9C` social frame (the U566 layout TVS Connect uses in
  `carbonEmission()`), which the dash latches for its Carbon Emission card —
  device-verified 2026-12-07 (probe byte 100 showed "100g", survived a
  Bluetooth disconnect, repeated frames set rather than add). The byte is the
  estimate in whole kg (cap 255), the only scale that fits a lifetime total
  in one byte; the dash renders it raw with its own "g" suffix. Ours remains
  an independent estimate (TVS Connect multiplies its figure by x0.8 for its
  phone UI) and is labelled as such in the app UI.
- Per-connection raw frame logs for passive decoding (the in-app protocol
  discovery and phone-frame debug cards were removed; logging itself remains).
  The card is observation-only: test/probe buttons were removed because they
  produced no useful cluster response. Only real cluster frames are counted.

## Future development (deferred)

### Cluster info / "traffic screens" — IMPLEMENTED with free APIs

The old eight-tab panel was removed because it only sent the screen-select
frame (`5B 4C 00 <id> ...`) on a manual button and never the required data
frame. Reverse engineering TVS Connect 8.14.3 recovered both halves:

- screen select — `TrafficSequence`: Weather `0x78`, Cricket `0x79`,
  Football `0x80`, verified in `com.tvs.ble.feature.utils.TrafficSequence`;
- data frames — weather `0x5D` (`createClimateData`), cricket `0x81`
  (`getCricketData`), football `0x91` (`getFootballData`), news `0x96`
  (`sendNewsHeadline`).

The traffic bridge runs while connected and no route/call/message owns the
dash. It is **on by default and the toggle is persisted**, so it no longer has
to be switched back on after every engine start; the toggle in More → Settings
remembers the rider's last choice. Weather has its own cadence: it is shown
**once for 10 seconds, then not again for five minutes** (no repeated writes,
which used to make the dash refresh continuously). Other screens (cricket with
runs, market, news) rotate in between.

Weather follows the rider: the freshest GPS fix taken while connected wins for
10 minutes, then the scooter's last-parked spot, then Hyderabad as the fixed
fallback. No extra battery scan is needed — the existing 2-second GPS listener
already supplies fixes. Weather and the cluster's temperature readout refresh
on the same five-minute beat. Data comes from keyless free APIs (Open-Meteo +
US AQI, ESPN cricket, Yahoo Finance for Nifty/Sensex, Google News RSS) — no TVS
cloud and no account.

The keepalive's byte 4 is the cluster's **own temperature readout**, encoded as
ambient °C + 40. It was hardcoded to 40, which is exactly why the dash showed
`0 °C`. It now uses live weather temperature (fetched by the traffic client),
falling back to the cold-start intake reading while the engine is off; 0 °C is
only sent when no reading exists at all.

The cycle now only selects screens that have real data: a cricket score with no
runs is skipped instead of showing "Yet to start", and no screen is selected
when all fetches failed (the old blank/zero rows). The bridge also pauses while
a route, call/message card or the READY TO GO notice owns the dash, so those
screens can no longer switch away and wipe the notice.

The Football screen is repurposed for **Nifty 50 vs BSE Sensex**, as requested:
team names become `NIFTY` / `SENSE`, and the score bytes carry the signed
change-percent ×10; the full values are also written on text row `0x63`.

Still deliberately excluded:

- **Fuel Saver / intelliGO** — no confirmed BLE toggle exists. The old tab
  inferred state from bit 7 of `0x11` byte 6, but the same bit is set by a voice
  button press, so it is unreliable. We do not drive it.
- Overview and Carbon tabs duplicate cards that already exist on Home/Rides.
- Social **unread counters** are mirrored on `0x9C` (confirmed by RE), but the
  old Social tab is not restored until its rendering is verified on hardware.

### Service records and other Meridian data — shipped

Meridian's garage data is now pulled live from the shared Supabase project
(RLS-scoped to the signed-in user) and shown read-only in Jupiter Connect:

- `fuel_fills` → `session/CloudGarageStore.kt` maps rows into `FuelLogStore`,
  deriving distance/mileage from consecutive odometer readings. This replaces
  the stale bundled `res/raw/fuel_logs.json` export, which the app no longer
  reads or uploads.
- `maintenance_logs` → a Service card shows next general-service due (last
  service km + 3000), km left at the live cluster odometer, past jobs and total
  service cost. No add/edit UI exists here; Meridian remains the writer.
- `vehicle_service_issues` → reported/open issues are cached for display.
- `vehicle_odometer` → live cluster odometer is pushed via the RPC
  `jc_report_odometer(p_vehicle, p_km, p_source, p_device_id)` (monotonic
  greatest; throttled to 1 km or 30 s). The cloud is the single source of
  truth; the local SharedPreferences copy is a cache that a pull overwrites.

Rides stay local-first in `RideStore` and are uploaded to `jc_rides`; settings
and the parked spot stay in `jc_app_state`.

The hand-written REST client now refreshes the Supabase access token from the
stored refresh token on any HTTP 401 and retries once. Without it, every read
failed hours after sign-in (Supabase tokens expire in about an hour) and the
Rides header showed "SYNC FAILED: FUEL, SERVICE, ISSUES, ODOMETER". The header
now also shows the underlying HTTP error when a sync fails.

Sign-in with the shared Meridian account is available in More → CLOUD SYNC
(the old More layout had only a Sign out button, so the cloud pull never ran
and past-month fuel bars went blank). The Rides header shows the last sync
time, or "OFFLINE - SIGN IN FOR FUEL HISTORY". The bundled fuel export is kept
as a display-only fallback before the first pull; it is never uploaded and a
successful cloud pull replaces it with the real Meridian fills.

### Other backlog

- Push Meridian migration `0058_vehicle_odometer_and_jc_tables.sql` to the
  shared Supabase project — it creates `jc_rides`, `jc_app_state` and
  `vehicle_odometer` plus the `jc_report_odometer` RPC. The JC-local
  `0001_jc_rides.sql` / `0002_jc_sync.sql` are reference-only and must NOT be
  pushed separately (they would conflict with the shared schema).
- Decode more of the candidate IDs from the frame logs; only proven codes get
  adopted into telemetry.
- Google Maps remaining distance: implemented (`NavParsing.findGoogleRemaining`
  + `effectiveRemaining`, wired in `MapsNotificationListener` for
  `com.google.android.apps.maps` only). The trip line
  ("6 hr 21 min · 307 km · 4:34 AM ETA" in subText, or the ETA live-update
  post / RemoteViews texts on newer builds — views rebuilt via
  `Notification.Builder.recoverBuilder`, inflated + `reapply()`ed in a
  Maps-package context and read by entry name (`nav_time`) when reflection
  is hidden-API blocked, plus a scan of all live Google notifications;
  Live-Update ProgressStyle posts have no custom view or trip text at
  all — their progress extras are the route odometer, remaining =
  progressMax − progress metres, verified on device with ADB dumpsys)
  is merged from every Google post
  before the maneuver guard, decreases between updates by odometer
  travelled, and is sent to the cluster in `0x4E` bytes 6–8. ETA goes out
  as separate hour/minute bytes (bytes 4/5) so trips over an hour render
  as h/min on the cluster instead of a raw minute count (378 min showed
  as "378" until split 6/18, device-verified 2026-12-07).

### Removed from More → Settings

Keyless entry, NAV DIAGNOSTICS (remaining-distance probe), ENGINE FRAME debug,
PHONE FRAME DEBUG and PROTOCOL DISCOVERY cards were removed at the user's
request, along with their backing debug state and the speculative `0x4E`
remaining-distance probe write path. The genuine `0x4E` navigation control
frame and `0x18` telemetry decoding are unchanged. The carbon estimate text was
kept as a standalone card.
