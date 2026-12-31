# Jupiter Connect major-update handoff — 2026-12-31

> **Execution update (2027-01-01):** the WIP described below was completed in
> the working tree: travel import/map/recording/sync is wired, ride metrics +
> from/to places sync, prefs/parking/signal cloud coverage was expanded,
> navigation paging/dead-reckoning/watchdog/card ownership was implemented,
> movement-aware signal policy and passed-junction lifecycle were added,
> Google-only traffic parsing and cricket selection were added, and migrations
> `0004`–`0006` were applied/verified remotely. The local unit/lint/release
> gate is green. Remaining work is real-device verification and any field-log
> refinements (especially overspeed/call nav-off behavior and Google traffic
> extras on the rider's phone).

> **Compaction handoff:** read this file first after compaction. It is the
> authoritative plan for the current uncommitted work plus the rider-reported
> cluster/navigation/signal/cloud issues. Do not restart the travel-map work from
> scratch; much of it already exists in the working tree.

## 0. Repository / release state

- Repo: `D:\JupiterConnect`
- Branch: `stable-b71e4ad-single-green`
- Last green/commit before this WIP: `87c8f22` —
  `[AI] Cluster trip mileage, intelliGO idle fuel, Maps fixes, nav/card reliability`
- That commit was pushed. GitHub PR creation was blocked by cached GitHub
  credentials returning `401 Bad credentials`; `gh auth login` or a valid
  `GH_TOKEN` is still needed.
- Compare/PR URL:
  `https://github.com/KRISHNASAIRAJ/Agentic_AI/compare/main...stable-b71e4ad-single-green?expand=1`
- Previous green gate before the new WIP: **256 unit tests**, `lintDebug`,
  `assembleRelease` all passed. APK from that green commit:
  `D:\JupiterConnect\app\build\outputs\apk\release\app-release.apk`
  (it does **not** contain the uncommitted travel-map WIP).
- Supabase project: `rkmouoglorsnijmemmcd`.
- Existing migrations: `0001_jc_rides.sql` … `0004_jc_rider_photo.sql`.
  New untracked migration: `0005_jc_travel.sql` (not yet applied).

### Current uncommitted WIP files

Modified:

- `app/src/main/java/com/jupiterconnect/sync/SupabaseClient.kt`
  - Added travel-track/import cloud methods, raw Timeline Storage upload/download,
    and `TravelStore.clearAll()` on sign-out.
- `app/src/main/java/com/jupiterconnect/ui/RedesignScreens.kt`
  - `JupiterShell` gained `scrollable: Boolean = true`; Find will use a fixed map
    region plus an independently scrolling lower section.

New files:

- `supabase/migrations/0005_jc_travel.sql`
  - `jc_timeline_imports`, `jc_travel_tracks`, RLS, indexes, private Storage
    bucket `jc-timeline-backups` + owner-folder policies.
- `app/src/main/java/com/jupiterconnect/travel/TravelTrack.kt`
- `app/src/main/java/com/jupiterconnect/travel/PolylineCodec.kt`
- `app/src/main/java/com/jupiterconnect/travel/TrackGeometry.kt`
- `app/src/main/java/com/jupiterconnect/travel/TimelineParser.kt`
- `app/src/main/java/com/jupiterconnect/travel/TrackImporter.kt`
- `app/src/main/java/com/jupiterconnect/travel/TraceAccumulator.kt`
- `app/src/main/java/com/jupiterconnect/travel/TravelStore.kt`
- `app/src/main/java/com/jupiterconnect/travel/TravelSync.kt`
- `app/src/main/java/com/jupiterconnect/ui/FindMap.kt`
- `app/src/main/java/com/jupiterconnect/ui/TravelOverlay.kt`
- `app/src/main/java/com/jupiterconnect/ui/ParkedPinOverlay.kt`

Not yet wired:

- `FindScreen.kt` still shows the old non-interactive `ParkingMapCard`; the new
  `FindMapCard`, mode toggle, intensity toggle and import card are not reachable.
- `MainActivity.kt` does not call `TravelSync.init()` / background sync.
- `ClusterService.kt` does not start/stop live travel recording or call
  `TravelSync.syncNow()` after ride end.
- No travel unit tests yet.
- No cloud-audit/ride-place work yet.

### Current WIP does NOT compile — known errors from `:app:compileDebugKotlin`

Run this first after compaction and fix before adding features:

1. `PolylineCodec.kt`
   - Kotlin bitwise complement is `Long.inv()`, not `!value`.
   - Use explicit Long literals (`0x1fL`, `0x20L`) in Long bit operations.
2. `TimelineParser.kt`
   - `org.json.JSONReader` / `org.json.JSONToken` are **not in Android's
     `org.json`**; they exist only in the JVM `org.json:json` test dependency.
   - Rewrite streaming parsing with `android.util.JsonReader` +
     `android.util.JsonToken`. Keep coordinate/time/segment cleaning in pure
     functions so those can still be unit-tested. Parser tests can use small
     hand-written strings; do not add Robolectric unless necessary.
3. `TravelSync.kt`
   - Fused location call passes a `Handler` where a `Looper` is expected.
     Pass `locationThread.looper`.
   - Resolve the resulting lambda/type inference errors after that.
4. `TravelSync.uploadRawTimeline()` return contract bug:
   - It currently returns the Storage path on success but an error string on
     failure, both non-null. The caller's `?: break` therefore cannot detect
     failure and may store an error message in `raw_storage_path`.
   - Change to a small `Result`/sealed outcome or return `null` on success and
     throw/return error separately; update caller.
5. `TravelStore.clearAll()` currently returns before resetting flows when the DB
   helper is null. Reset `_tracks`/`_imports` regardless.
6. Move `TravelStore.init()` SQLite work off the main thread or make it cheap
   enough; `TravelSync.init()` should launch a background reload.

---

## 1. Confirmed product decisions from the rider

1. The supplied Google Timeline file is the source for historical coverage.
   - Cutoff: **23 May 2026, 00:00 Asia/Kolkata**, inclusive.
   - Show **all movement types** in the historical layer, not only motorcycles.
2. Find screen gets a toggle between:
   - **Parked** — current parked-location map;
   - **Covered** — all roads/areas roamed since 23 May.
3. Covered roads are red. Add a second toggle:
   - **Normal** — uniform red route lines;
   - **Intensity** — repeated roads render stronger/deeper/wider using a local
     visit-frequency grid. No direction-specific colours.
4. From now on Jupiter Connect records live rides/traces and adds them to the same
   red coverage layer.
5. Map must be finger-operable: one-finger pan, pinch zoom, double-tap zoom,
   fling. No on-screen `+`/`−` zoom buttons.
6. Back up **normalized routes + live tracks + import metadata + the original
   raw Timeline JSON** to cloud.
7. Cloud backup of **everything** is top priority: all ride metrics, settings,
   signals, parking extras/photo, travel data, garage/fuel data and existing
   app-state data must be accurate, restorable and retry-safe.
8. Traffic information must come **only from Google Maps data** (notification,
   extras/RemoteViews, and optionally a Google Maps accessibility reader). Do not
   add TomTom/HERE/Mapbox/other traffic providers. If Google does not expose the
   data, show nothing rather than inventing it.
9. For each ride, store **from** and **to** location names/coordinates from now on.
10. Signal timing must become movement-aware:
    - Free-left/slip-lane moves must not show a normal left-red countdown; use
      the straight-through phase when available, otherwise show `FREE LEFT`.
    - Right-turn countdown must use the right-turn movement/model, not blindly the
      approach-compass model.
    - Do not show a passed junction from ~500 m away; once passed, hide it until a
      real U-turn/re-approach or a new ride.
11. Long navigation text must be fully readable by swapping non-empty pages like
    the roundabout swap. Stop repeatedly alternating blank text frames with real
    text during normal display. Blank frames are allowed only for one-time owner
    transitions/cleanup.
12. Distances below 50 m must count down accurately (`50, 40, 30, 20, 10 m`) and
    a U-turn/immediate next turn must update immediately.
13. Fix navigation disappearing and not returning.
14. Fix incoming-call card overlap with navigation/roundabout text. Calls should
    occupy the bottom caller area and must not overwrite the maneuver text row.
15. Cricket must show which match is live and stop overlapping other cards.
    “Hospitality” is not a known feature/string in this repo — clarify with rider
    after the plan; do not invent a module.

---

## 2. Supplied Timeline file analysis

Source path (temporary upload; do not hard-code it in app):

`C:\Users\krish\AppData\Local\Temp\opencode\uploads\9703973b-40e3-4810-8100-f7529ea3bfc4\Timeline (1).json`

Measured:

- Raw size: 56,543,755 bytes (~53.92 MiB).
- Gzip size at level 6: ~3.73 MiB (~6.9% of raw), safely under the 50 MiB
  Storage object limit.
- The file is truncated inside `rawSignals` near Dec 25, but `semanticSegments`
  is complete and ends before `rawSignals` at byte ~21.5 MB. The parser must stop
  after `semanticSegments` for the Android format, so the truncated tail is
  harmless.
- `semanticSegments`: 26,341 total.
- `timelinePath` segments: 13,129; total path points: 101,022.
- Since 2026-05-23 IST:
  - 1,570 path segments;
  - 17,093 path points;
  - paths on 221 days.
- Path point interval distribution in the cutoff set:
  - median 300 s (5 min);
  - p75 600 s; p90 720 s; p99 2,100 s; max 6,660 s.
- Activity types in file include `MOTORCYCLING` (2,705),
  `IN_PASSENGER_VEHICLE` (2,113), `WALKING` (964), `IN_BUS` (274),
  `CYCLING` (224), `IN_TRAIN` (57), `IN_TAXI` (25), etc.

Consequence:

- Historical Timeline polylines are sparse. They show coverage at city/area zoom
  but may cut corners at close zoom. The export does **not** contain Google's
  road-snapped geometry. Do not promise exact lane-level historical road
  painting. Live Jupiter tracks are dense (1 s / 3 m) and will be road-accurate.
- Optional improvement: parse `rawSignals[].position` as a second dense source
  for the recent ~30 days when present, merged/deduped with `timelinePath`.
  Older May–Nov history remains sparse.
- Do not use a third-party map-matching/traffic service. OSM tiles and the
  existing OSM static speed-limit lookup are not traffic data.

---

## 3. Workstream A — finish the Covered map + travel cloud backup

### A1. Data model and local store

Keep the planned SQLite database `jupiter_travel.db`:

- `tracks`: one continuous polyline segment per row.
- `imports`: one row per imported Timeline file hash.
- Indexes on start time and bbox.
- Local SQLite is source of truth for the map; UI must work offline.
- All writes off the main thread.

Track identity:

- Timeline: `tl_<sha256 of ordered time+rounded coords>`.
- Live: `live_<rideStartMs>_<partIndex>`.
- Re-importing the same file or a later export containing the same path must not
  duplicate roads.

Geometry pipeline:

1. Parse coordinates, timestamps and mode.
2. Filter to cutoff and valid lat/lng.
3. Deduplicate exact time/coordinate points.
4. Split on long gaps / impossible jumps.
5. Simplify with Ramer–Douglas–Peucker (~8 m Timeline, ~4 m live).
6. Encode with the Google polyline algorithm at 1e5 precision.
7. Store bbox, distance, point count, mode and source.

### A2. Timeline import UX

- Use `ActivityResultContracts.OpenDocument`; no storage permission.
- Accepted MIME types: `application/json`, `text/plain`,
  `application/octet-stream`.
- Import runs in `TravelSync.importTimeline(uri, displayName)`:
  1. Stream raw bytes to gzip file + SHA-256 hash.
  2. Stream-parse `semanticSegments` with `android.util.JsonReader`.
  3. Build tracks and insert into SQLite.
  4. Insert import summary.
  5. Trigger cloud sync.
- UI states: `Reading`, `Loading N points`, `Backing up`, result/error.
- If the same hash exists, do not re-import; still trigger sync.
- The import card shows route count, total km, first day and backup status.

### A3. Live recording

- Start fused high-accuracy updates when a ride is active/connected:
  - interval ~1 s; min displacement ~3 m;
  - reuse the foreground location service already declared in the manifest.
- Feed fixes to `TraceAccumulator`.
- Accept only fresh, accurate, plausible fixes; ignore stationary jitter under
  ~4 m.
- Split after a >2 min GPS gap with >80 m displacement.
- Persist every accepted segment immediately.
- Checkpoint upload every ~60 s and at ride end/BLE disconnect.
- Stop recording when no active ride; do not track parked time.

### A4. Map UI

- Replace `ParkingMapCard` usage in `FindView` with the new fixed-height
  `FindMapCard`; remove or retain the old preview-only composables if still used
  by previews.
- Layout must not put the map inside the outer vertical scroll:
  - header + Parked/Covered toggle fixed;
  - map ~300 dp fixed;
  - lower content (`ParkingInfoCard` or `CoveredMapCard`, then Signals) scrolls
    independently.
- Enable `setMultiTouchControls(true)`, disable built-in zoom buttons, keep
  north-up (no rotation gesture overlay).
- Use OSMDroid's existing tile source/cache. Add visible
  `© OpenStreetMap contributors` attribution linking to the copyright page.
- Keep the OSM User-Agent app-specific and cache tiles normally; no bulk
  prefetch/offline area download.
- Darken only the tile overlay with a `ColorMatrixColorFilter`; route and pin
  overlays must stay bright red/white.
- `TravelOverlay` draws batched paths, not one OSMDroid `Polyline` per segment.
  It filters by map bounds and uses precomputed segments.
- Intensity mode uses a ~25 m spatial cell and distinct-track visit count:
  - 1 visit: alpha ~70, thin;
  - 2: alpha ~135;
  - 3–4: alpha ~195;
  - 5+: alpha 255, wider.
- Camera:
  - Parked mode centers/animates to the parked pin.
  - Covered mode fits all track bounds on first entry or after a new import.
  - Do not refit on every live track update; preserve pan/zoom.
- Add a small loading/empty state for Covered mode with `Import Timeline`.

### A5. Cloud travel schema and sync

`0005_jc_travel.sql` already contains the intended schema. Verify before applying:

- `jc_timeline_imports` unique `(user_id, file_hash)`.
- `jc_travel_tracks` unique `(user_id, client_id)`.
- RLS select/insert/update own rows.
- Storage bucket private; object path must be
  `<auth.uid()>/timeline_<hash>.json.gz`; policies use
  `(storage.foldername(name))[1] = auth.uid()::text`.

Sync behavior:

- Push pending imports and tracks in batches ≤100.
- Only mark local rows synced after a successful HTTP response.
- Pull all pages (`limit=400` tracks, `200` imports) and merge without clobbering
  local pending rows.
- Trigger sync on:
  - sign-in;
  - app/activity foreground;
  - Find screen manual “Back up now”;
  - import completion;
  - live ride checkpoint/end;
  - network restore;
  - existing periodic sync loop.
- Expose backup status: `Backed up`, `Backing up…`, `Waiting for cloud backup`,
  `Offline · saved on this phone`.

---

## 4. Workstream B — cloud backup completeness audit (top priority)

The current cloud story is incomplete. Do not only back up travel data.

### B1. Ride metrics are not fully uploaded

`Ride` locally persists ~34 fields, but `SupabaseClient.uploadRide()` currently
sends only the base columns and `jc_rides` lacks most metric columns. The download
parser already reads many future columns, but upload and schema do not provide
them.

Create `0006_jc_ride_metrics_places.sql` adding nullable/default columns for:

- `trip_mileage_kmpl integer`
- `overspeed_ms bigint`, `overspeed_max_kmh integer`
- `harsh_brake_count integer`, `harsh_accel_count integer`
- `eco_mode_ms bigint`, `power_mode_ms bigint`, `cold_heavy_throttle_ms bigint`
- `iss_ms bigint`, `iss_stops integer`
- `start_battery_min_v double precision`
- `cruise_rpm_per_kmh double precision`
- `zero_to_sixty_raw integer`, `max_engine_temp_c integer`
- `cluster_avg_speed_kmh integer`
- `inj_vol_delta integer`, `engine_run_delta integer`,
  `dist_trav_delta integer`, `inj_time_max integer`,
  `isg_blink_max integer`, `ota_max integer`
- `from_lat double precision`, `from_lng double precision`, `from_place text`
- `to_lat double precision`, `to_lng double precision`, `to_place text`

Then update:

- `SupabaseClient.uploadRide()` to send every field.
- `downloadRides()` mapping already mostly exists; verify all new fields map.
- `RideStore` serialization already stores these locally; add from/to fields and
  preserve old-row parsing with defaults.

### B2. Settings and prefs currently uploaded but never restored / not uploaded

`buildAppStateJson()` uploads many values, but `restoreAccountStateFromCloud()`
restores only some. Add a versioned **prefs bundle** to `jc_app_state.details`
for non-secret SharedPreferences, with typed values.

Include these files/keys:

- `jupiter_device`: last BLE address/name and non-device-specific UI flags only.
  Exclude `user_disconnected` and battery-whitelist prompt? Those are device-local
  and may remain local; last address is useful but not user-critical.
- `jupiter_ride_store`: all scalar ride/odometer/trip/DTE/ETA/carbon keys except
  the serialized `rides` list (rides sync through `jc_rides`) and transient
  `live_speeds`/`live_throttles` if they are only current-ride buffers.
- `jupiter_parking`: note, reminder time, photo URI/local reference.
- `jupiter_warmup_notice`: last day.
- `jupiter_eco_saver`: seconds/km/litres.
- `ride_screen`: selected filter/tab if simple.
- Existing ClusterService prefs:
  - `weather_city`
  - `traffic_enabled`
  - `cluster_dnd`
  - `cluster_whatsapp`, `cluster_instagram`,
    `cluster_weather`, `cluster_sports`
  - `driving_mode`
  - `auto_sync`
  - `coach_comments`
  - navigation/phone mirroring
  - legacy caller packet debug flag if retained
  - all speed-alert settings already explicit.

Exclude:

- `jupiter_supabase` entirely — access/refresh tokens must never be copied into
  app-state or another table.
- OSMDroid tile cache.
- Raw frame logs/crash logs unless explicitly exported.
- Large image bytes inside generic prefs; images go to Storage/base64 tables.

Restore policy:

- On reinstall/sign-in, restore missing keys.
- Do not overwrite a newer local value with an older cloud value where a timestamp
  exists (speed alert already uses this pattern).
- Cumulative counters use max/newest-valid.
- After restore, update StateFlows/repositories, not only SharedPreferences.

### B3. Parking note, reminder and photo

Current `ParkingRepository` stores note/photo URI/reminder locally, but app-state
syncs only coordinates/accuracy/time/approximate.

- Add `parking_note` and `parking_reminder_at_ms` to app-state JSON and restore
  through `ParkingRepository.updateExtras()`.
- Parking photo:
  - compress/copy to app-private JPEG ≤ ~1280 px;
  - upload to private Storage bucket `jc-parking-photos` at
    `<uid>/parking.jpg` (or a small base64 table if Storage policy proves
    troublesome);
  - store `parking_photo_path` in app-state;
  - download on restore and call `ParkingRepository.updateExtras(photoUri=...)`.
- Add the parking bucket/policies to `0006` or extend `0005` before it is applied.

### B4. Signals

`jc_signal_data` already exists and syncs the signal document. Verify:

- Junctions, samples, candidates, tombstones, auto-learning flag and manual
  recorder state are all included in `SignalRepository.exportDocument()`.
- Add `movement` to each sample JSON (see Workstream E) and parse it back.
- Cloud restore must happen before the first signal upload after login; current
  code already has this guard for signal backup — preserve it.
- `SignalSnapshot` local Downloads/backup remains as an extra offline export.

### B5. Garage/fuel/service

Audit `CloudGarageStore` against `jc_fuel_logs`, Meridian garage tables and
`jc_app_state.cloud_odometer_km`:

- fills insert/update/delete;
- maintenance logs;
- service issues;
- odometer;
- sync label/last success.
Do not break Meridian-owned tables; Jupiter remains a writer only where it already
has policies/RPCs.

### B6. Sync health and error semantics

Add a small `CloudSyncHealth` state (object/StateFlow) with:

- last success epoch;
- last error;
- pending rides/tracks/imports/photos/settings count;
- currently syncing boolean.

Update it from ride sync, app-state sync, signal sync, travel sync and photo sync.
Show a compact line in Settings/Cloud Sync. Never mark a batch synced when HTTP
failed. Preserve retry/backoff and 401 refresh.

---

## 5. Workstream C — navigation distance, text paging and disappearance

### C1. Exact sub-50 m countdown

Root cause hypothesis: Google's notification often publishes only thresholded
distances (`50 m`, then arrival), while the cluster frame can display any integer
metres. The app currently forwards the notification value and has no local
dead-reckoning for the final metres.

Add pure `ManeuverDistanceTracker`:

- Inputs:
  - notification turn distance + maneuver key + timestamp;
  - GPS/cluster speed and traveled distance;
  - optional odometer delta.
- State:
  - last reported distance;
  - estimated distance;
  - anchor time/position;
  - completed/waiting-next state.
- Rules:
  - A fresh notification distance wins and re-anchors.
  - Between notifications, decrement estimated distance by actual traveled metres
    (GPS haversine or cluster speed × dt).
  - Clamp at 0; never increase except a new notification.
  - Below ~100 m, update the control frame at least every 1 s or every ~5 m.
  - Output integer metres so the cluster can show `40/30/20/10`.
  - If a U-turn/heading reversal is detected while old distance <80 m, mark the
    maneuver stale/completed immediately, clear the stale `50 m`, and wait for the
    next Maps maneuver. Do not invent the next turn.
  - When a new maneuver title/pictogram arrives, reset distance and page state
    immediately and wake the bridge instead of waiting up to 1.5 s.

Feed it from:

- `MapsNotificationListener` when a new `NavInstruction` is published;
- `ClusterService.adoptLiveFix()` / telemetry speed updates.

### C2. Full long-text paging without blank-frame flicker

Replace the sliding `NavScroll.window()` behavior for long text with word-aware
pages:

- New pure `TextPager.pages(text, width = 17)`:
  - split on word boundaries;
  - hard-split only a word longer than 17;
  - no empty pages.
- Display page 1 immediately; alternate pages every ~2.5 s, similar to the
  roundabout swap.
- Keep roundabout special handling, but make it use the same non-empty page
  writer.
- Do **not** send `buildNavText("")` between normal pages. Consecutive non-empty
  text changes are accepted by the cluster (the roundabout swap already proves
  this pattern).
- Blank release is allowed only:
  - once when ownership changes from a full-screen card back to nav;
  - after call/alert/cricket/weather cleanup;
  - when leaving signal dummy-nav.
- Track last sent text + owner in a `ClusterRowWriter` so duplicate writes and
  unnecessary blanks are removed.

### C3. Navigation disappearing / not returning

Current bridge is a long coroutine loop. Harden it:

- Wrap each loop iteration in `try/catch`; rethrow `CancellationException`, log
  other errors and continue after a short delay. One BLE write/JSON error must not
  permanently kill navigation.
- Add a watchdog: if `navInstruction != null`, mirroring is on, BLE is connected,
  and no `0x4E` control frame has been sent for >5 s, cancel/restart
  `startNavigationBridge()`.
- On BLE reconnect, if a `NavInstruction` is still held, set `navRowDirty` and
  immediately re-send control + current page.
- Notification removal:
  - keep the delayed clear + active-notification check;
  - after listener rebind, reconcile active Google/Maps notifications;
  - do not clear on a transient remove/repost;
  - clear only when no Maps navigation notification remains for the grace period.
- Persist the latest nav instruction briefly (≤60 s) so service recreation can
  restore it; do not restore an old route after a process death much later.
- Make the bridge tick ~500 ms for responsiveness, but throttle identical control
  frames to ~1 s and text writes to the existing safe cadence. Use a wake trigger
  when a new instruction arrives.

---

## 6. Workstream D — card ownership and overlap (alert, call, cricket)

Introduce an explicit owner state machine, even if implemented as fields/helper
functions rather than a large architecture rewrite:

`NONE`, `NAV`, `SIGNAL`, `CALL`, `MESSAGE`, `ALERT`, `CRICKET`, `WEATHER`.

Rules:

- Only the owner writes the shared text row.
- Full-screen traffic/cricket/weather cards must cause the nav bridge to pause
  both `0x4E` control and `0x4F` text writes for the card hold. Today the traffic
  bridge switches screens while the nav bridge can keep writing, causing overlap.
- When the card ends, clear/restore once and re-assert the current nav control +
  text or dummy signal frame.

### D1. Overspeed alert overlap

Current `fireSpeedAlert()` keeps the nav bridge writing `0x4E` control during the
burst. That likely keeps the bottom ETA/distance bar alive under/over the alert.

Plan:

1. On alert start:
   - set owner `ALERT`;
   - send `buildNavOffFrame()` once to leave nav-assist/bottom-bar mode;
   - send the genuine high-speed alert frame repeatedly for the existing short
     burst (~5 × 700 ms).
2. During the burst, nav bridge writes neither control nor text.
3. On finish/cancel:
   - send one cleanup/blank if required;
   - if navigation is active, re-send `buildNavControl(current...)` and the
     current non-empty text page;
   - if no navigation but a signal is active, restart dummy-nav signal;
   - otherwise restore the default screen.
4. Verify on device whether nav-off causes an acceptable clean alert and restore.
   If the cluster instead requires control to remain, keep control but suppress
   all text and do not send nav-off; choose based on a captured video/FrameLog.
   Do not invent a new alert frame.

### D2. Incoming call overlap

Current call code mirrors caller text onto `0x4F` while the nav bridge skips text.
That mirror is the likely overlap with maneuver/roundabout text.

Plan:

- Remove the `0x4F` caller mirror as the primary path.
- Send only the genuine `0x43` caller frame at the existing cadence.
- Set owner `CALL`; nav bridge skips text. Decide control policy on device:
  - preferred: keep `0x4E` control only if the bottom caller card is visually
    separate and no maneuver text is written;
  - if `0x43` is hidden in nav-assist mode, send nav-off while the call rings and
    restore nav after the call card ends.
- After call cleanup, blank-release once and re-assert nav/signal.
- Messages already use `0x53` + `0x4C`; keep them off `0x4F`.

### D3. Cricket match identity and overlap

Current label bug:

- `matchLine` accepts `c.match` only if it contains `c.team1` (an abbreviation
  such as `IND`) or `" IND "`. ESPN's label is usually `"India vs South Africa"`
  or an event short name, so the condition fails and the cluster falls back to
  `IND VS RSA`, hiding the actual match/series.

Fix:

- Extend `TrafficClient.Cricket` with `eventName`, `series`, `statusText`,
  `format` as available.
- Preserve ESPN `event.shortName`/`name` as the match label without abbreviation
  filtering.
- Select the correct live event when multiple India matches exist:
  - prefer status in-progress;
  - prefer senior men's/women's international over A/U19 only when both are live?
    Better: choose the event with the most complete current innings and highest
    event importance; expose all candidates in debug log.
- Cluster rows:
  - row 1: match label, word-paged if >17 chars;
  - row 2: score;
  - optional row 3/rotation: series/format/status if protocol rows support it.
- Cricket is a full-screen owner: nav bridge must pause while its screen hold is
  active; after hold, restore nav/default cleanly.
- Add parser tests using saved ESPN header/scoreboard JSON fixtures, including
  multiple live matches and full country names.

---

## 7. Workstream E — movement-aware signal timing

### E1. Model intended movement

`SignalSample.movement` already exists but is mostly unused. Populate it from two
sources:

1. **Navigation maneuver (best while Maps is active):**
   - Add a `TurnKind` parser/classifier: `STRAIGHT`, `LEFT`, `RIGHT`,
     `SLIGHT_LEFT`, `SLIGHT_RIGHT`, `UTURN`, `ROUNDABOUT`, `FREE_LEFT`,
     `UNKNOWN`.
   - Detect free-left/slip-lane wording (`free left`, `left slip`,
     `keep left` where it is not a normal turn — use conservative phrase rules
     and tests).
   - When within ~120 m of a learned junction and the maneuver matches its
     approach, tag the current approach with that movement.
2. **GPS trajectory after crossing:**
   - New pure `JunctionMovementClassifier`: compare pre-junction bearing with
     bearing 30–80 m after the stop/junction.
   - |delta| <35° = STRAIGHT; +35..150° = RIGHT (bearing increases clockwise);
     −35..−150° = LEFT; >150° = U_TURN.
   - Use this to label auto stops and historical samples.

### E2. Prediction key and display

Move from `junction + approach Side` to
`junction + approach Side + Movement` where enough samples exist.

Display policy:

- `FREE_LEFT`:
  - do not show a left-red countdown;
  - if a straight model exists, show its phase/seconds with an `S` prefix, e.g.
    `S GREEN 12s` / `S RED 34s`;
  - otherwise show `FREE LEFT`.
- `STRAIGHT`: use straight movement model; fall back to existing side model only
  if movement-specific data is absent.
- `RIGHT`: use right-movement model when confidence/sample count is sufficient;
  header can be `R RED 34s` / `R GREEN 9s`.
- `LEFT`: same with `L`.
- If movement-specific model is absent and the generic side model is ambiguous,
  hide rather than show a confidently wrong countdown. Log the reason.
- Keep the direction cycle line (`N:R E:G ...`) as secondary body data; do not
  put junction names on the cluster text row.

### E3. Stop showing passed junctions

Current `signalApproachEligible()` can reinitialize state after 60 s and the
500 m radial query can still include a passed junction.

Fix with a hard approach lifecycle:

- Track `closestM`, `passed`, `lastSeenAtMs`, `exitBearing`.
- Once `d > closestM + 40 m` and forward projection is negative/past the junction,
  mark `passed = true` for this ride/approach.
- Do not reset `passed` merely because 60 s elapsed. Reset only when:
  - distance becomes <100 m again (real U-turn/re-approach), or
  - a new ride/ignition cycle starts.
- Select by forward distance, not radial distance:
  - display window roughly 20–280 m ahead depending on speed;
  - lateral threshold ~80–120 m;
  - after forward < −20 m, never select.
- Keep sticky junction ID while approaching to avoid TNGOS/IRDAI flapping.
- If navigation is active, use maneuver distance and junction proximity as an
  additional gate.
- Add unit tests for: passed junction at 500 m hidden, U-turn re-approach shown,
  adjacent junctions do not flip, free-left policy, right-model selection.

### E4. Accuracy

- Use fused/high-accuracy fixes for stop detection and bearing; ignore low
  accuracy >50 m for movement classification.
- Preserve existing cycle reconciliation and confidence checks.
- Log selected junction, side, movement, model keys, phase and seconds in one
  deduped `SIGNAL cluster:` line for field diagnosis.
- Do not change `writeSignalRow()`'s 0x4F byte path except removing unnecessary
  blank writes where the new row writer handles ownership.

---

## 8. Workstream F — Google-only traffic display + road speed limits

### F1. Google traffic extraction

Do not add non-Google traffic APIs.

Phase 1 — notification/extras parser:

- Extend `NavParsing`/new `GoogleTrafficParser` to extract only Google-published
  traffic facts from title/text/bigText/subText/extras/RemoteViews:
  - congestion level: `heavy traffic`, `slow traffic`, `traffic jam`,
    `congestion`;
  - delay minutes when the traffic context is in the same string
    (`8 min delay`, `+6 min`, `slow for 12 min`);
  - segment length when Google publishes it
    (`1.2 km of slow traffic`, `traffic for 800 m`);
  - incidents already parsed (accident/road closed/road work).
- Avoid treating the normal ETA trip line as a traffic delay.
- Store a `TrafficAdvisory(level, delayMin, lengthM, text, atMs)` in a repository
  or on `NavInstruction`.
- Cluster display, only when data exists:
  - one short line such as `TRAFFIC 1.2KM`;
  - alternate with `+8 MIN` or incident line;
  - keep the turn instruction as the primary content; traffic gets a limited slot
    (e.g. one 4 s slot every 12–16 s).
- If Google gives only “Heavy traffic” with no distance/delay, show
  `HEAVY TRAFFIC`; do not fabricate length.

Phase 2 — optional accessibility reader:

- If notification data is insufficient and the rider accepts a new accessibility
  permission, add a read-only `MapsTrafficAccessibilityService` for
  `com.google.android.apps.maps`.
- It may read visible traffic chips/content descriptions, never click or perform
  actions.
- Extract the same `TrafficAdvisory` model and feed the same cluster renderer.
- This is Google Maps screen data; no third-party traffic provider.
- Ship Phase 1 first; decide Phase 2 after a real ride log shows missing fields.

Diagnostics:

- Add a dedicated `TRAFFICDBG` log line dumping traffic-like notification texts,
  extras keys and recovered RemoteViews text. Ask rider to reproduce a known red
  traffic segment and share the frame log.

### F2. Overspeed auto limit

Existing OSM Overpass static `maxspeed` lookup remains acceptable for the speed
limit itself (not traffic congestion), but improve it:

- Query with geometry and select the nearest drivable way matching heading, not
  just any tagged way within 25 m.
- Cache by OSM way ID plus spatial cell; persist the last limit cache across
  service restarts.
- Keep last known limit for longer on transient Overpass failure.
- Source priority:
  1. Google Maps speed-limit text/extras if reliably present;
  2. OSM `maxspeed`;
  3. manual slider fallback.
- A 40 km/h tag must produce a 40 km/h alert threshold; verify
  `effectiveSpeedLimit()` clamps only to the protocol range and does not round
  40 to 60.
- Add tests for `parseMaxspeed`, `pickLimit`, source priority and hold-on-failure.

---

## 9. Workstream G — ride from/to

- Add `fromLat/fromLng/fromPlace` and `toLat/toLng/toPlace` to `Ride` with
  defaults so old serialized rows still parse.
- Ride start:
  - when a new ride starts (`RideStore.onConnected()` genuine new ride /
    ignition-on transition), snapshot the best current location;
  - persist pending start coordinates immediately;
  - reverse geocode off the main thread using Android `Geocoder`, then
    `TrafficClient.reversePlace()` fallback.
- Ride end:
  - use the last live fix, then parked location if needed;
  - reverse geocode the destination;
  - always store coordinates even if the place name fails.
- Include fields in local ride serialization and cloud migration/upload/download.
- Optionally show `From → To` in Ride details after the data path is green; the
  critical requirement is capture + cloud backup.

---

## 10. Verification, build and release

### Unit tests to add/update

- `PolylineCodecTest`: encode/decode round-trip, negative deltas, empty list.
- `TimelineImportTest`: exact Android `semanticSegments` shape, legacy
  `timelineObjects`, cutoff, degree-symbol coordinates, truncated rawSignals
  tolerance, dedupe.
- `TrackGeometryTest`: distance, bbox, RDP, gap/jump splitting, live fix filter.
- `TraceAccumulatorTest`: stationary jitter, gap split, stable live ID.
- `TextPagerTest`: word boundaries, no empty pages, long words, roundabout
  compatibility.
- `ManeuverDistanceTrackerTest`: 50 m dead reckoning, new notification reset,
  U-turn stale reset, no negative distance.
- `SignalMovementClassifierTest`: straight/left/right/U-turn bearing deltas.
- `SignalDisplayPolicyTest`: free-left, right model, passed-junction hiding.
- `GoogleTrafficParserTest`: delay/length/heavy/incident strings and ETA
  non-matches.
- `CricketSelectionTest`: full-name labels, multiple live matches, score parsing.
- `RidePlaceSerializationTest`: old 34-field rows parse; new fields round-trip.
- Update existing tests if `NavScroll`/signal/navigation behavior changes.

### Gate

Run from `D:\JupiterConnect`:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

Fix all errors and lint blockers. AppDoctor-style checks still apply: no
hardcoded secrets, no `console.log`/`Log.d` spam in new code beyond existing
patterns, no empty catch, no `eval`/WebView JS sinks, exact dependency versions
already managed by Gradle.

### Manual/on-device checklist

1. Import the supplied Timeline JSON from the phone file picker; verify
   23 May cutoff, red coverage, Normal/Intensity toggle, pinch/drag/double-tap.
2. Airplane mode: map and imported tracks remain; live trace records; sync
   pending; after reconnect it uploads and reinstall/restore works.
3. Apply `0005` and `0006` in Supabase SQL Editor; verify rows and Storage
   object under the user folder.
4. Start a ride with Maps navigation:
   - sub-50 m counts down;
   - U-turn/immediate turn updates;
   - long street text pages fully without repeated blank flicker;
   - roundabout exit swap still works;
   - navigation survives BLE reconnect and notification reposts.
5. Trigger overspeed: alert is clean, bottom map text/bar does not remain
   overlapping, nav restores after alert.
6. Receive a call during navigation/roundabout: caller card is bottom-only,
   maneuver text is not overwritten, nav restores after call.
7. Cricket: correct match label and score, no overlap with nav, card restores
   previous screen.
8. Signals:
   - free-left shows no false red countdown;
   - right turn uses right timing;
   - passed junction disappears and does not reappear at 500 m;
   - U-turn re-approach works.
9. Traffic line appears only when Google exposes traffic data.
10. Ride history shows/stores from/to and cloud row contains all metric columns.

### PR

After green build and commit:

```powershell
git add -A
git commit -m "[AI] Covered-roads map/cloud backup, nav card state machine, movement-aware signals"
git push
```

Then create PR with `gh pr create --base main --head stable-b71e4ad-single-green`
if auth is fixed, or give the rider the compare URL. Do not claim PR opened until
GitHub API returns the PR URL.

---

## 11. Recommended implementation order after compaction

1. Read this file and `git status`; inspect the WIP files listed in §0.
2. Fix the known compile errors in §0 and get `compileDebugKotlin` green.
3. Finish Workstream A wiring (FindScreen, MainActivity, ClusterService recording,
   sync triggers), but do not yet polish map visuals beyond basic function.
4. Do Workstream B cloud completeness + migration `0006`; this is the rider's top
   priority and protects all existing metrics.
5. Add travel/cloud/ride-place tests and run the full gate once.
6. Workstream C distance/text/nav-watchdog.
7. Workstream D card ownership (alert/call/cricket).
8. Workstream E movement-aware signals.
9. Workstream F Google traffic + speed-limit polish.
10. Workstream G ride from/to if not already done with B1.
11. Full tests/lint/release build, manual checklist, commit/push/PR.

## 12. Open questions for the rider

- What does “hospitality” refer to? There is no matching feature/string in the
  current app.
- For overspeed and calls, is a brief full nav-off/restore acceptable if it gives
  a clean non-overlapping card, or must the map/ETA bar remain visible?
- After a real ride through a known red traffic segment, share the latest
  `FrameLog`/`NAVDBG` lines so the Google-only traffic parser can use the exact
  fields Google publishes on this phone.
- Provide a valid `GH_TOKEN` or run `gh auth login` if the PR must be created by
  the agent.
