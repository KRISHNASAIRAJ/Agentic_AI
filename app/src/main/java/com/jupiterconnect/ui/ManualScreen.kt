package com.jupiterconnect.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jupiterconnect.BuildConfig
import com.jupiterconnect.ui.theme.JupiterColors

/**
 * In-app user manual: what the app does, how to set it up, every cluster and
 * voice feature, cloud/records, reliability, troubleshooting and the technology
 * behind it. Content is plain data ([MANUAL_PARTS]) rendered by collapsible
 * cards, so it ships inside the APK, needs no network and no WebView.
 */
@Composable
fun ManualScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ManualHero()
        MANUAL_PARTS.forEachIndexed { partIndex, part ->
            ManualPartHeader(partIndex, part.title)
            part.sections.forEach { section -> ManualSectionCard(section) }
        }
        ManualFooter()
    }
}

// ---------------------------------------------------------------------------
// Content model
// ---------------------------------------------------------------------------

private sealed interface ManualBlock {
    data class Paragraph(val text: String) : ManualBlock
    data class Bullets(val items: List<String>, val ordered: Boolean = false) : ManualBlock
    data class Note(val text: String) : ManualBlock
    data class KeyValue(val label: String, val text: String) : ManualBlock
}

private data class ManualSection(
    val title: String,
    val subtitle: String,
    val blocks: List<ManualBlock>,
    val expandedByDefault: Boolean = false,
)

private data class ManualPart(val title: String, val sections: List<ManualSection>)

private fun p(text: String) = ManualBlock.Paragraph(text)
private fun b(vararg items: String) = ManualBlock.Bullets(items.toList())
private fun steps(vararg items: String) = ManualBlock.Bullets(items.toList(), ordered = true)
private fun note(text: String) = ManualBlock.Note(text)
private fun kv(label: String, text: String) = ManualBlock.KeyValue(label, text)

private fun section(
    title: String,
    subtitle: String,
    vararg blocks: ManualBlock,
) = ManualSection(title, subtitle, blocks.toList(), expandedByDefault = false)

/** A section that starts expanded (the essentials on first open). */
private fun openSection(
    title: String,
    subtitle: String,
    vararg blocks: ManualBlock,
) = ManualSection(title, subtitle, blocks.toList(), expandedByDefault = true)

// ---------------------------------------------------------------------------
// Content
// ---------------------------------------------------------------------------

private val MANUAL_PARTS: List<ManualPart> = listOf(
    ManualPart(
        "Start here", listOf(
            openSection(
                "What Jupiter Connect is", "A companion for the Jupiter 125 cluster",
                p("Jupiter Connect links your Android phone to the SmartXonnect instrument cluster of a TVS Jupiter 125 over Bluetooth Low Energy. The cluster is the display; the phone is the brain that decodes telemetry, mirrors navigation, relays calls and messages, and keeps your ride records."),
                p("It is an independent interoperability project: no TVS account, no TVS cloud, and nothing is sent to TVS. Data stays on the phone and, if you sign in, in your own cloud account."),
                note("Set things up and read the cluster only while parked. Do not operate the phone while riding."),
            ),
            section(
                "What you need", "Phone, scooter and permissions",
                b(
                    "A TVS Jupiter 125 with the SmartXonnect cluster (it advertises as TVS BT / TVSBT).",
                    "An Android phone with Bluetooth LE, Android 8.0 (API 26) or newer.",
                    "Bluetooth, Location and Notifications permissions; Contacts and Call log for names; Notification access for navigation, calls and messages.",
                    "The phone within a few metres of the scooter. BLE range is roughly 10-30 m in open air, less through a body, a pocket or metal.",
                    "The Jupiter Connect APK installed on the phone.",
                ),
            ),
            openSection(
                "First-time setup", "Pair the cluster once",
                steps(
                    "Switch the scooter ignition ON. The engine does not need to run.",
                    "Hold the MODE button on the speedometer for about 5 seconds until the cluster shows BT PAIR.",
                    "Open Jupiter Connect and grant the permissions it asks for.",
                    "Enable Notification access for Jupiter Connect (More > Permissions does it for you).",
                    "On Home, tap Find cluster and choose the TVSBT... device.",
                    "Tap the scooter icon on the Fuel card to turn driving mode ON. This is the master switch for all Bluetooth work.",
                    "If a battery-optimisation card appears, tap Fix and allow Jupiter Connect to run unrestricted.",
                ),
                note("Without Notification access the app still connects, but navigation, calls and message cards silently do nothing. That is an Android rule, not an app bug."),
            ),
            section(
                "Every day: riding and parking", "Once paired, the link looks after itself",
                b(
                    "Keep driving mode ON. After the first link the app reconnects by itself: a quick direct retry first, then a controller-side auto connect that waits for the bike with the screen off.",
                    "The phone can stay in your pocket with the screen off. A foreground service and a partial wake lock keep the link alive.",
                    "When the ignition goes off the link drops; the ride is saved and the parking spot is captured automatically and backed up.",
                    "Turn driving mode OFF when you want the app to stop touching Bluetooth.",
                ),
            ),
        ),
    ),
    ManualPart(
        "The app", listOf(
            section(
                "Home", "Bike at a glance",
                b(
                    "Fuel ring: 6-segment fuel level from the cluster, plus engine temperature and battery voltage.",
                    "Scooter icon: driving mode on/off - the master Bluetooth switch.",
                    "THIS WEEK: distance ridden this week; tap it to open your weekly stats - this week's bars, rides and riding time, with an optional comparison against last week inside that screen.",
                    "Odometer card: live odometer (falls back to the last reading or the cloud value) and your all-time best speed.",
                    "Cluster link card: connected address or last-seen time, the current link error, and Find my cluster / Reconnect.",
                    "Range and average economy from the cluster; when disconnected the last known values stay, with the time they were seen.",
                    "Cold-start card: warm-up progress while the engine heats.",
                ),
            ),
            section(
                "Ride", "The live trip",
                b(
                    "Speed gauge and status chips (Connected, Eco/Power, Ignition ON/OFF).",
                    "Route card: current turn, remaining distance and ETA from the mirrored maps app, with shortcuts to Google Maps and Mappls.",
                    "Fuel, range, economy and engine-temperature tiles.",
                    "Trip strip: odometer, current trip distance and top speed.",
                    "Throttle and engine-load bars.",
                    "Diagnostics: the raw values behind the tiles, useful when something looks wrong.",
                ),
            ),
            section(
                "Rides", "History, stats and the coach",
                b(
                    "Recorded distance and rides, best top speed, and the carbon estimate.",
                    "Eco Saver fuel-mode savings when the cluster has logged Eco time.",
                    "Six-month distance history - tap a bar to read its km.",
                    "The two newest ride cards: tap to expand average/top/min, per-ride mileage, idle time and the full coach notes.",
                    "View all rides, the overall stats section, and fuel-month history.",
                ),
            ),
            section(
                "Find", "Where you parked",
                b(
                    "Parked-spot map (OpenStreetMap) with the address and when it was saved.",
                    "Walking distance, time and compass bearing from your current position.",
                    "Save current location, open walking directions in Google Maps, or share the spot.",
                    "Signals below: junctions are learned automatically from repeated stops while riding - no setup. The card shows the nearest junction, its per-side sample coverage (arrows), the learned green/amber/red timings and a live countdown when you are close.",
                    "Details: switch sides, mark a free left, or add a timing by hand (colour + how long it lasts). Junctions lists everything learned, with import/export.",
                ),
                note("The map needs internet for tiles; the saved coordinates and distance work offline. Signal learning stays on the phone and is backed up to your account when signed in."),
            ),
            section(
                "More", "Devices and settings",
                b(
                    "Profile and rider name, the cluster device card (connect / forget / all devices), and the settings list: Cluster display, Notifications, Overspeed alert, Rider greeting, Service issues, Permissions, Cloud sync and this User manual.",
                    "Log out and the app version live at the bottom.",
                ),
            ),
            section(
                "Home-screen widget", "2x2 Last ride",
                p("The Last ride widget shows the latest ride's distance, average/top speed and duration. Tap it to open that ride. It updates when a ride is saved or after a sync - no polling, no Bluetooth."),
            ),
        ),
    ),
    ManualPart(
        "On the cluster", listOf(
            section(
                "Navigation mirroring", "Turn-by-turn on the dash",
                p("Jupiter Connect reads the turn-by-turn notification from Google Maps, Mappls or Waze and draws it on the cluster: maneuver icon, instruction text, distance and ETA."),
                b(
                    "Notification access is required.",
                    "Remaining kilometres use Google Maps' own progress when it posts it, so the number decreases as you move; it is anchored to your scooter's odometer and briefly holds the last value if Maps stops posting.",
                    "An ETA above an hour is sent as hours + minutes (the cluster shows 6h 18m, not a raw 378).",
                    "Approaching a learned signal, the cluster text rows count down the current phase (RED 100s / GREEN 30s) - the map and control frame keep flowing.",
                    "Screen-off works: the app keeps the notification listener rebound.",
                ),
            ),
            section(
                "Calls and messages", "Names, WhatsApp and group chats",
                b(
                    "Incoming and outgoing calls show the contact name (or number) on the cluster.",
                    "Outgoing calls are labelled Calling <name> because the cluster protocol has no direction field.",
                    "SMS and WhatsApp show sender and text. WhatsApp is tracked with the app's own counters; the envelope icon is fixed by the cluster firmware.",
                    "A group-summary notification never overwrites a per-chat card.",
                    "Do Not Disturb hides all notification cards, and while it is on the other notification switches are inactive.",
                    "Missed calls are counted into the keepalive so the dash's missed-call page is right.",
                ),
            ),
            section(
                "Media buttons", "The cluster controls your music",
                p("The media buttons on the cluster (play/pause, next/previous, volume) are forwarded to the phone's active media session, so music keeps playing in your pocket."),
            ),
            section(
                "Weather and traffic screens", "Ambient temperature and rotating cards",
                b(
                    "Ambient temperature is shown on the dash and follows the rider's current location, not the ride-start point.",
                    "Traffic screens rotate weather, cricket, sports, market and news headlines every 8 seconds while linked; turn them off under Notifications > Traffic screens.",
                    "The Weather, Sports, WhatsApp and Instagram switches decide which cards are allowed.",
                ),
            ),
            section(
                "Overspeed alert and DND", "Dash-owned warnings",
                kv("Overspeed alert", "Choose a 40-80 km/h limit in 1 km/h steps, or turn Auto from road on: the limit then follows the OpenStreetMap speed limit of the road under you, with the slider as fallback. The dash shows HIGH SPEED ALERT once for 3-4 seconds when you cross the limit, then again every 20 seconds while you stay above it; it stops below the limit. No phone notification or vibration."),
                kv("Do not disturb", "Hides cluster notification cards. When it is on, the other notification switches are inactive, and vice versa."),
                note("The limit is stored on the dash, so it can keep working after the phone disconnects."),
            ),
            section(
                "Rider greeting", "Name and photo on connect",
                p("On connect the cluster can greet you by name and show a rider photo. Set the name and pick a photo under More > Rider greeting. The photo is resized, sent to the cluster once and kept locally for the next connection."),
            ),
            section(
                "Display, ride mode and trips", "Brightness, M6/M7/M10, Trip A/B",
                b(
                    "Brightness: levels 1-5, applied to the dash. Auto brightness uses level 5 from 6 AM to 6 PM and level 3 at night. Changes sync to the cloud and are restored after an update.",
                    "Ride mode: M6, M7 or M10.",
                    "Trip A/B: Show selects that trip on the cluster; Reset clears it. The tile shows that trip's own distance and economy once the cluster reports them.",
                ),
            ),
            section(
                "Carbon estimate", "What the number on the dash means",
                p("The Rides tab estimates the CO2 you have avoided from the odometer and fuel economy (the cluster's own figure when available), a 10% idle share and 2.31 kg CO2 per litre of petrol."),
                p("The same figure is sent once at connect to the dash's Carbon Saving card, which always renders a fixed \"g\" suffix. The app sends whole kilograms, so 25 on the dash means 25 kg - read it that way. The card is a dash-menu page and cannot be forced from the phone."),
            ),
            section(
                "Cold start and engine temperature", "Warm-up tracking",
                p("While the engine warms up, the cold-start card tracks temperature toward 57 C with a slow, smooth animation. Completion is remembered per IST day, so a restart or update does not replay it; a fully cooled engine starts a fresh warm-up from its actual temperature."),
            ),
            section(
                "Service issues and reminders", "From your service records",
                b(
                    "Open service issues from your cloud garage appear under More > Service issues. Tap one for details; Mark resolved removes it from the cloud.",
                    "The due point is the last general service record + 3000 km, not the dash lamp. If the dash lamp disagrees it is shown only as a note.",
                    "Reminders fire every 50 km from 2700 km after the last service.",
                ),
            ),
        ),
    ),
    ManualPart(
        "Voice", listOf(
            section(
                "Voice assistant", "The handlebar microphone button",
                p("Press the microphone button on the handlebar. Jupiter Connect listens for about 5 seconds, answers out loud and can put the reply on the cluster. The starter button does not open voice."),
                b(
                    "Navigate to <place>, or nearest petrol pump / hospital / restaurant.",
                    "Pause navigation, resume navigation, what is my ETA.",
                    "Weather, will it rain.",
                    "Brightness up/down, volume up/down.",
                    "Do not disturb on/off, speed alert on/off.",
                    "Where am I, save this location.",
                    "News headlines, cricket score, football score.",
                    "Next song, previous song, play music.",
                ),
                note("Voice needs the app running, the microphone permission and English (India) recognition. Some commands depend on the connected link."),
            ),
        ),
    ),
    ManualPart(
        "Records and cloud", listOf(
            section(
                "Rides, fuel and stats", "What is recorded",
                p("A ride starts when the cluster connects and ends when the link drops or you press Disconnect. Each saved ride keeps distance, duration, average/top speed, idle time, per-ride mileage from that ride's own trip meter, and the coach's notes."),
                p("Fuel fills and service records are not typed in here: they come from your Meridian cloud garage (fuel fills, maintenance logs, service issues) and feed mileage, monthly history and the coach. The scooter's odometer is backed up to the same cloud."),
                note("Coach comments are generated on the phone from your metrics and history - no AI service is called and nothing leaves the device for them."),
            ),
            section(
                "Cloud sync and account", "Optional, same account as Meridian",
                b(
                    "Sign in with the same email/password account you use for Meridian (Supabase Auth).",
                    "Auto sync uploads rides and app state (settings, parked spot, warm-up day, rider name) and pulls rides, fuel, service, issues and odometer.",
                    "Everything works offline; sync resumes when the network returns.",
                    "Sign out from More. The app keeps working locally; cloud features pause.",
                ),
            ),
        ),
    ),
    ManualPart(
        "Reliability", listOf(
            openSection(
                "How the link stays alive", "Foreground service, keepalive, auto reconnect",
                p("BLE is kept up by a foreground service (connected device + location) with a persistent notification and a partial wake lock. A keepalive frame is written every 2 seconds, so the cluster never sees an idle link. Writes are serialized and paced."),
                p("If the link drops, recovery is hybrid: two quick direct retries (2 s, 5 s), then one pending auto connect handed to the Bluetooth controller, which scans with the screen off, has no timeout, and reconnects as soon as the bike reappears. It is recycled every 10 minutes if stuck. No connection-priority change is ever requested - that would shorten Android's 20 s supervision timeout to 5 s, and this cluster drops on parameter updates."),
                p("The app also watches link health: RSSI once a minute, a 30 s no-frame watchdog, and a TX-dead escalation (8 rejected keepalives in a row force a clean reconnect)."),
            ),
            section(
                "If the link drops", "The OxygenOS checklist",
                p("OnePlus/OxygenOS is the main external cause of screen-off drops. Allow these, and recheck after every OxygenOS update - updates silently revert them:"),
                steps(
                    "Battery > App battery management > Jupiter Connect: Allow background activity ON, Allow auto-launch ON.",
                    "Turn OFF Pause app activity if unused (App info).",
                    "Battery optimisation: Don't optimise.",
                    "Lock Jupiter Connect in the recent-apps list.",
                ),
                note("More > Permissions shows what the app can detect, and every service start logs a LINK ENV line with the battery, background, bond and Bluetooth state."),
            ),
        ),
    ),
    ManualPart(
        "Reference", listOf(
            section(
                "Settings reference", "Every switch in More",
                kv("Cluster display", "Brightness (1-5 or Auto day/night), ride mode (M6/M7/M10), Trip A/B show and reset."),
                kv("Notifications", "Calls & messages, navigation mirroring, traffic screens, Do Not Disturb, WhatsApp, Instagram, clear counters, weather, sports, coach comments."),
                kv("Overspeed alert", "Enable the dash alert, follow the road limit automatically, and choose the fallback 40-80 km/h limit."),
                kv("Rider greeting", "Name on connect on/off and the rider photo."),
                kv("Service issues", "Open cloud issues; tap for details, mark resolved."),
                kv("Permissions", "The six app permissions, battery/background health and the OxygenOS checklist."),
                kv("Cloud sync", "Auto-sync state, sync now, and the signed-in account."),
                kv("User manual", "This screen."),
            ),
            section(
                "Troubleshooting", "Quick fixes",
                kv("Cluster never appears", "Ignition ON and MODE held to BT PAIR; Bluetooth on; close TVS Connect if it holds the link; check the Nearby devices permission; scan again."),
                kv("Connects, but navigation is blank", "Enable Notification access, then start the route in Maps."),
                kv("No calls or messages", "Grant Contacts and Call log; turn Notifications and phone mirroring on; turn DND off."),
                kv("Drops with the screen off", "Fix battery optimisation and background restriction; apply the OxygenOS checklist; keep driving mode on."),
                kv("Dash shows 0g carbon or no card", "The value is sent at connect and the card is a dash-menu page; 25g is read as 25 kg."),
                kv("Trip tile says no data", "Tap Show while connected; the values come from the cluster."),
                kv("Brightness does not change", "Connect the cluster; a change made while disconnected is sent automatically after the next successful link."),
                kv("Service lamp stays on", "That lamp belongs to the dash; the app's due point comes from service records."),
                kv("Widget is empty", "Place it again, open the app once and save a ride."),
                kv("Play Protect blocks install", "Turn off Play Protect scanning while installing (then re-enable), or install over ADB."),
                kv("Voice does not open", "Use the handlebar microphone button, not the starter."),
                kv("Weather looks stale", "Grant location, remove battery restrictions, and check the app's weather line in the frame log."),
            ),
            section(
                "Privacy and permissions", "Where the data goes",
                b(
                    "No TVS account and no TVS cloud - the cluster link is local Bluetooth only.",
                    "Contacts and call log are read only to show names and the missed-call count.",
                    "Location is used for the parked spot, weather and the Find screen.",
                    "Notification access reads maps, call and message notifications for mirroring.",
                    "Frame and carbon logs are written to Downloads/JupiterConnect and pruned automatically to the newest files.",
                    "Cloud data goes to your personal Supabase account only when you sign in.",
                ),
            ),
            section(
                "Known limits", "What it cannot do",
                b(
                    "BLE range is physics: the phone must be near the scooter. The app reconnects automatically when it is back in range.",
                    "Android only in this build.",
                    "The cluster is a small ASCII display with fixed layouts; some cards (like carbon) are dash-menu pages the phone cannot force.",
                    "The dash's carbon unit is fixed \"g\" - read the number as kilograms.",
                    "Fuel and service data depend on the Meridian cloud account.",
                    "Ride coach text is generated locally from templates.",
                ),
            ),
            section(
                "Technology under the hood", "How it is built",
                b(
                    "Kotlin + Jetpack Compose + Material 3, single-Activity Android app; minSdk 26, targetSdk 35.",
                    "Android BluetoothGatt over the TVS SmartXonnect GATT service; CCCD notifications; serialized no-response writes; MTU exchange before discovery.",
                    "Foreground service (connected device + location) with a partial wake lock, START_STICKY, and restart after boot or app update.",
                    "Kotlin coroutines and StateFlow for state; SharedPreferences for durable settings; offline-first.",
                    "NotificationListenerService parses maps, call and message notifications.",
                    "Android SpeechRecognizer for voice, AudioManager for media keys.",
                    "osmdroid (OpenStreetMap) for the parked map; fused location for fresh fixes.",
                    "Supabase (Auth + Postgres REST/RPC) for optional cloud sync.",
                    "Classic RemoteViews 2x2 home-screen widget.",
                    "The TVS SmartXonnect protocol was reverse-engineered from the official TVS Connect APK with community references; no TVS code or keys are used.",
                    "JUnit unit tests, GitHub Actions CI and the local AppDoctor gate before every build.",
                ),
            ),
        ),
    ),
)

private val MANUAL_FOOTER =
    "Jupiter Connect ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) · " +
        "Independent project, not affiliated with TVS Motor Company. " +
        "TVS, Jupiter and SmartXonnect are trademarks of their owners."

// ---------------------------------------------------------------------------
// Rendering
// ---------------------------------------------------------------------------

@Composable
private fun ManualHero() {
    Column(
        Modifier.fillMaxWidth()
            .background(JupiterColors.RedTint, RoundedCornerShape(20.dp))
            .border(0.5.dp, JupiterColors.Outline, RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).background(JupiterColors.Accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MenuBook, null, Modifier.size(18.dp),
                    JupiterColors.OnSurface)
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text("USER MANUAL", fontSize = 11.sp, letterSpacing = 1.sp,
                    color = JupiterColors.Accent)
                Text("Jupiter Connect", fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Everything the app does, how to set it up, and how the phone talks to " +
                "the cluster. Tap a section to open it.",
            fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant,
        )
    }
}

@Composable
private fun ManualPartHeader(index: Int, title: String) {
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, top = 16.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("%02d".format(index + 1), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp, color = JupiterColors.Accent)
        Spacer(Modifier.width(8.dp))
        Text(title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp, color = JupiterColors.OnSurfaceVariant)
    }
}

@Composable
private fun ManualSectionCard(section: ManualSection) {
    var expanded by rememberSaveable(section.title) {
        mutableStateOf(section.expandedByDefault)
    }
    Column(
        Modifier.fillMaxWidth()
            .background(JupiterColors.Low, RoundedCornerShape(18.dp))
            .border(0.5.dp, JupiterColors.Outline, RoundedCornerShape(18.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(section.title, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    color = JupiterColors.OnSurface)
                if (section.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(section.subtitle, fontSize = 12.sp,
                        color = JupiterColors.OnSurfaceVariant)
                }
            }
            val rotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                label = "manualChevron",
            )
            Icon(Icons.Rounded.ExpandMore,
                if (expanded) "Collapse" else "Expand",
                Modifier.size(20.dp).rotate(rotation),
                JupiterColors.OnSurfaceVariant)
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                section.blocks.forEach { block -> ManualBlockView(block) }
            }
        }
    }
}

@Composable
private fun ManualBlockView(block: ManualBlock) {
    when (block) {
        is ManualBlock.Paragraph -> Text(
            block.text, fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant,
        )
        is ManualBlock.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.items.forEachIndexed { index, item ->
                Row {
                    Text(
                        if (block.ordered) "${index + 1}." else "\u2022",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = JupiterColors.Accent,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(item, fontSize = 13.sp, color = JupiterColors.OnSurfaceVariant)
                }
            }
        }
        is ManualBlock.Note -> Row(
            Modifier.fillMaxWidth()
                .background(JupiterColors.RedTint, RoundedCornerShape(12.dp))
                .padding(10.dp),
        ) {
            Icon(Icons.Rounded.Info, null, Modifier.size(16.dp), JupiterColors.Accent)
            Spacer(Modifier.width(8.dp))
            Text(block.text, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
        is ManualBlock.KeyValue -> Column {
            Text(block.label, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                color = JupiterColors.OnSurface)
            Spacer(Modifier.height(2.dp))
            Text(block.text, fontSize = 12.sp, color = JupiterColors.OnSurfaceVariant)
        }
    }
}

@Composable
private fun ManualFooter() {
    Spacer(Modifier.height(6.dp))
    Text(
        MANUAL_FOOTER,
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
        fontSize = 11.sp, color = JupiterColors.OnSurfaceVariant,
    )
}
