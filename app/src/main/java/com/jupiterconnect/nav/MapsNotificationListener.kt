package com.jupiterconnect.nav

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract.PhoneLookup
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.res.Resources
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import android.util.Log
import androidx.core.content.ContextCompat
import com.jupiterconnect.debug.FrameLog
import com.jupiterconnect.session.RideStore
import com.jupiterconnect.transport.ClusterRepository

/**
 * Reads turn-by-turn from any maps app. This is the same approach the official
 * TVS app uses: the cluster does not know what a maps app is, so we take the
 * instruction from the notification and forward it over BLE.
 *
 * Notification access is a Settings toggle, not a runtime permission -
 * without it this service never receives anything and mirroring silently
 * does nothing.
 */
class MapsNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        // This service can be the first entry point in a fresh process: the
        // system rebinds it after every app update, before any screen opens.
        // RideStore.init() is what loads its SharedPreferences handle, and
        // without it every ETA sample write below was a silent no-op
        // (Personal ETA stuck at 0 of 5). init() is guarded, so the usual
        // screens-first start is unaffected.
        RideStore.init(applicationContext)
    }

    /**
     * On (re)bind - app install/update, OxygenOS unbind/rebind - seed the
     * remaining distance from notifications that are ALREADY live, so the
     * cluster does not wait for Maps' next post (which can be a while when
     * stationary, and may never re-fire for the existing post at all).
     */
    override fun onListenerConnected() {
        super.onListenerConnected()
        // Adopt a navigation session persisted before this bind (update,
        // rebind or process kill mid-route) so its sample still measures
        // the whole route. When no Maps notification lives any more the
        // route ended while we were away: close the session out now.
        if (!navSessionActive) {
            RideStore.pendingNavEtaSession()?.let { (start, eta) ->
                navSessionActive = true
                navSessionStartMs = start
                navSessionEta = eta
            }
        }
        val anyMapsLive = runCatching {
            activeNotifications?.any { it.packageName in MAP_PACKAGES && it.isOngoing }
        }.getOrDefault(false) == true
        if (navSessionActive && !anyMapsLive) {
            RideStore.finishNavEtaSession(System.currentTimeMillis())
            navSessionActive = false
            navSessionStartMs = 0L
            navSessionEta = 0
        }
        val (found, texts) = scanActiveGoogleRemaining()
        val value = if (found >= 0) found else scanActiveProgressRemaining()
        if (value >= 0) {
            val odoNow = runCatching { ClusterRepository.telemetry.value.odometerKm }
                .getOrDefault(0.0)
            lastRemaining = value
            lastRemainingAtMs = System.currentTimeMillis()
            remainingAnchorMeters = value
            remainingAnchorOdoKm = odoNow
            val live = ClusterRepository.navInstruction.value
            if (live != null && live.provider == GOOGLE_MAPS_PKG &&
                live.remainingMeters != value
            ) {
                ClusterRepository.navInstruction.value =
                    live.copy(remainingMeters = value)
            }
            Log.i(TAG, "onListenerConnected remaining=${value} m rv=${texts.size}")
            FrameLog.note(
                "NAV REMAINING google-connect ${"%.1f".format(value / 1000.0)} km")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        // Calls and messages mirror to the cluster independently of navigation;
        // the maps-only whitelist below still governs the navigation text row.
        // One malformed chat notification must never take down the app process.
        runCatching { handlePhoneEvent(n) }.onFailure {
            com.jupiterconnect.debug.FrameLog.note(
                "MSG parse error: ${it.message?.take(80) ?: "unknown"}")
        }
        val extras = n.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        // STRICT whitelist only. No heuristic or flag-based detection: the
        // cluster must show ONLY navigation from a known maps app, never a
        // call, message, or any other ongoing notification that happens to
        // carry a title and text.
        if (n.packageName !in MAP_PACKAGES) return
        // Promoted/live-update navigation posts may not carry the ongoing
        // flag; a navigation-category post from a known maps app still counts.
        val promotedOngoing = runCatching {
            extras.getBoolean("android.promotedOngoing", false) ||
                extras.getBoolean("android.isPromotedOngoing", false)
        }.getOrDefault(false)
        if (!n.isOngoing && n.notification.category != Notification.CATEGORY_NAVIGATION &&
            !promotedOngoing
        ) return

        // Maps remove + re-post their ongoing notification on every update.
        // ANY post from a maps app proves the route is still alive - cancel a
        // pending clear even when this particular post is a junk/partial one
        // the guard below rejects. Without this, a rejected repost leaves the
        // clear armed and the cluster goes blank until the next accepted post.
        pendingClear?.let { handler.removeCallbacks(it) }
        pendingClear = null

        // Google Maps remaining-km, merged from EVERY Google post: Maps puts
        // the trip line ("6 hr 21 min · 307 km · 4:34 AM ETA" in subText) on
        // its own ETA/live-update notification, which the maneuver guard
        // below may reject. Stash it here so the next accepted turn post -
        // and the live cluster instruction - always carry a real "km left".
        // Google Maps only: other providers keep their existing paths.
        val isGoogleMaps = n.packageName == GOOGLE_MAPS_PKG
        // The title and the live-update chip are next-turn figures, never the
        // trip total - keep them out of every remaining-distance scan.
        val turnOnly = turnOnlyTexts(title, extras)
        var googleRemoteTexts: List<String> = emptyList()
        if (isGoogleMaps) {
            val actionTitles = n.notification?.actions
                ?.mapNotNull { it.title?.toString() }.orEmpty()
            val extrasCandidates = buildList {
                add(subText); add(bigText); add(text)
                addAll(actionTitles)
                addAll(collectExtraTexts(extras).filterNot { it in turnOnly })
            }
            var stashed = NavParsing.findGoogleRemaining(*extrasCandidates.toTypedArray())
            if (stashed < 0) {
                // Trip line may live only inside Maps' custom-view ETA card
                // (RemoteViews): harvest its texts (reflection, then view
                // inflation) and scan again before giving up on this post.
                googleRemoteTexts = collectRemoteViewTexts(n.notification, inflate = true)
                if (googleRemoteTexts.isNotEmpty()) {
                    stashed = NavParsing.findGoogleRemaining(
                        *(extrasCandidates + googleRemoteTexts).toTypedArray())
                }
            } else {
                googleRemoteTexts = collectRemoteViewTexts(n.notification, inflate = false)
            }
            if (stashed < 0) {
                // The trip-line post may have arrived while the listener was
                // unbound (OxygenOS rebind) - scan every live Google
                // notification before accepting that this shape hides it.
                val (activeFound, activeTexts) = scanActiveGoogleRemaining()
                googleRemoteTexts = (googleRemoteTexts + activeTexts).distinct()
                if (activeFound >= 0) stashed = activeFound
            }
            if (stashed < 0) {
                // Live-Update ProgressStyle posts carry no trip text at
                // all; their progress extras are the route odometer
                // (progressMax = route metres, progress = metres driven).
                val progRemaining = googleProgressRemaining(
                    extras, NavParsing.findDistance(title))
                if (progRemaining >= 0) {
                    stashed = progRemaining
                    val delta = progRemaining - lastProgressLogValue
                    if (delta >= 100 || delta <= -100) {
                        lastProgressLogValue = progRemaining
                        FrameLog.note(
                            "NAV REMAINING google-progress ${"%.1f".format(progRemaining / 1000.0)} km")
                        Log.i(TAG, "remaining progress=${progRemaining} m")
                    }
                }
            }
            val odoNow = runCatching { ClusterRepository.telemetry.value.odometerKm }
                .getOrDefault(0.0)
            val anchoredNow = NavParsing.anchoredRemaining(
                remainingAnchorMeters, remainingAnchorOdoKm, odoNow)
            // Title distance, else the last real turn distance, is the turn
            // figure the total is never allowed to collapse into.
            val turnNow = NavParsing.findDistance(title)
                .let { if (it >= 0) it else lastKnownDistance }
            if (stashed >= 0 && !NavParsing.looksLikeTurnDistance(
                    stashed, turnNow, anchoredNow)
            ) {
                lastRemaining = stashed
                lastRemainingAtMs = System.currentTimeMillis()
                remainingAnchorMeters = stashed
                remainingAnchorOdoKm = odoNow
                val live = ClusterRepository.navInstruction.value
                if (live != null && live.provider == GOOGLE_MAPS_PKG &&
                    live.remainingMeters != stashed
                ) {
                    ClusterRepository.navInstruction.value =
                        live.copy(remainingMeters = stashed)
                    FrameLog.note(
                        "NAV REMAINING google ${"%.1f".format(stashed / 1000.0)} km")
                }
            }
        }

        // Google Maps posts multiple ongoing notifications while navigating:
        // the real turn instruction AND a near-empty one whose title is only a
        // distance ("0 m") but whose subText says "Arrive 5:49 pm". Taking that
        // junk one made the cluster flicker between the real instruction and a
        // bare "0m". Require the TITLE itself to contain a real maneuver word
        // (turn/head/continue/left/right/...) and to not be distance-only.
        // Mappls sometimes puts the maneuver in TEXT while Google Maps puts it
        // in TITLE. Since only known maps apps can reach this point, accept
        // either field - this keeps both providers working.
        val hasManeuver = MANEUVER_WORDS.any { title.contains(it, true) || text.contains(it, true) }
        // Mappls' real navigation notification is often just "5 m" +
        // "15.5 km • 27 min • 11:11 pm ETA" - no maneuver word at all. Accept
        // it when it carries both a distance and a time/trip signal. A junk
        // distance-only notification (e.g. bare "0 m") still fails this test.
        val hasDistance = NavParsing.findDistance(title, text, bigText, subText) >= 0
        val hasTime = text.contains("min", true) || subText.contains("arrive", true) ||
            NavParsing.findTripDistance(title, text, bigText, subText) >= 0
        val hasNavMetrics = hasDistance && hasTime
        if (!hasManeuver && !hasNavMetrics) return

        // This is the notification we accepted - remember its key so a junk
        // Maps notification being removed cannot clear the real instruction.
        activeKey = n.key

        val parsed = NavParsing.parse(title, text, bigText, subText)

        // Android 16 Maps uses a promoted "Live Update" notification. Its chip
        // shows "40 m" from android.shortCriticalText, which is NOT one of
        // TITLE/TEXT/BIG/SUB. Scan every extra value (not just CharSequences)
        // so that chip distance reaches the cluster.
        val extraTexts = collectExtraTexts(extras)
        var distance = parsed.distanceMeters
        if (isGoogleMaps && !hasManeuver &&
            (NavParsing.findDistance(title) < 0 || distance == 0)
        ) {
            // Metrics-only Google post (ETA/live-update): its distance is the
            // trip total, captured as remaining above - never the turn
            // distance. Keep the last real turn distance instead of showing
            // the trip total (or a junk "0 m") as the next-turn figure.
            distance = -1
        } else if (distance < 0) {
            distance = NavParsing.findDistance(*extraTexts)
        }
        // Total remaining distance. Google Maps: the metrics-line parser
        // over subText/bigText/text (+ extras/RemoteViews), title excluded.
        // Other providers: explicit "remaining" phrases, then Mappls'
        // "15.5 km • 27 min • ETA" trip format, over all texts.
        val foundRemaining = if (isGoogleMaps) {
            val googleCandidates = buildList {
                add(subText); add(bigText); add(text)
                addAll(n.notification?.actions?.mapNotNull { it.title?.toString() }.orEmpty())
                addAll(extraTexts.filterNot { it in turnOnly })
                addAll(googleRemoteTexts)
            }
            val fromTexts = NavParsing.findGoogleRemaining(*googleCandidates.toTypedArray())
            if (fromTexts >= 0) fromTexts
            else googleProgressRemaining(extras, distance)
        } else {
            val remainingCandidates = buildList {
                addAll(listOf(title, text, bigText, subText)); addAll(extraTexts)
            }
            NavParsing.findRemaining(*remainingCandidates.toTypedArray()).let { r ->
                if (r >= 0) r else NavParsing.findTripDistance(*remainingCandidates.toTypedArray())
            }
        }
        // A metrics-only update (Mappls "5 m" + "15.5 km • 27 min • ETA") has
        // no maneuver word. Parsing it fresh turns the arrow into "straight"
        // and the text row into "5 m" - that is the visible blinking. Reuse the
        // last real turn until a notification actually carries a new one.
        val maneuver = if (hasManeuver) parsed.maneuver else lastManeuver.ifBlank { parsed.maneuver }
        val pictogram = if (hasManeuver) parsed.pictogram else lastPictogram
        val street = if (hasManeuver) parsed.street else lastStreet
        lastManeuver = maneuver
        lastPictogram = pictogram
        lastStreet = street

        // Maps apps post several notifications and each update can omit some
        // fields. Hold each last real value so one partial update cannot blank
        // the distance, ETA or trip total. The hold is long because Google Maps
        // can go many seconds between real updates - a short hold made the
        // cluster flip back to "0m"/"0.0 km" between them.
        val now = System.currentTimeMillis()
        fun keep(found: Int, last: Int, at: Long): Int =
            if (found >= 0) found else if (last >= 0 && now - at <= VALUE_HOLD_MS) last else found

        val effectiveDistance = if (distance >= 0) {
            lastKnownDistance = distance
            lastDistanceAtMs = now
            distance
        } else keep(distance, lastKnownDistance, lastDistanceAtMs)

        val foundEta = parsed.etaMinutes
        val effectiveEta = if (foundEta > 0) {
            lastEta = foundEta
            lastEtaAtMs = now
            foundEta
        } else keep(foundEta, lastEta, lastEtaAtMs).coerceAtLeast(0)

        // Personal ETA needs the ETA published at the START of this route and
        // the real time until navigation ended. Capture it here rather than at
        // ride start, because riders usually begin navigation after mounting.
        if (effectiveEta > 0) {
            if (!navSessionActive) {
                navSessionActive = true
                navSessionStartMs = now
                // Keep this first ETA: it is Maps' prediction for this route,
                // which is what the personal factor corrects. Later updates
                // merely count down toward arrival.
                navSessionEta = effectiveEta
                // Mirror to prefs: an update/rebind recreates this service
                // and the in-memory fields alone would lose the sample.
                RideStore.beginNavEtaSession(navSessionStartMs, navSessionEta)
            }
        }

        // Google Maps never publishes the trip total in its notification. When
        // a total IS seen once (Mappls, or Maps' route-start notification),
        // anchor it to the odometer and decrease it as the bike moves - that
        // gives Google Maps a live "km left" instead of a stuck 0.0 km.
        val odoKm = runCatching { ClusterRepository.telemetry.value.odometerKm }.getOrDefault(0.0)
        // A found value that merely matches the next-turn distance is the turn
        // figure leaking in from some text/progress source - never anchor the
        // trip total (or the live field) on it.
        val anchoredKm = NavParsing.anchoredRemaining(
            remainingAnchorMeters, remainingAnchorOdoKm, odoKm)
        val usableRemaining =
            if (NavParsing.looksLikeTurnDistance(foundRemaining, effectiveDistance, anchoredKm))
                -1
            else foundRemaining
        if (usableRemaining >= 0) {
            remainingAnchorMeters = usableRemaining
            remainingAnchorOdoKm = odoKm
            lastRemaining = usableRemaining
            lastRemainingAtMs = now
        }
        val effectiveRemaining = NavParsing.effectiveRemaining(
            foundMeters = usableRemaining,
            anchorMeters = remainingAnchorMeters,
            anchorOdoKm = remainingAnchorOdoKm,
            odoKm = odoKm,
            lastMeters = lastRemaining,
            lastAtMs = lastRemainingAtMs,
            nowMs = now,
            holdMs = VALUE_HOLD_MS,
            turnMeters = effectiveDistance,
        )

        // Diagnostic snapshot so one screenshot on the Rides tab shows exactly
        // what Maps published and what we parsed/sent - no more guessing.
        ClusterRepository.navDebug.value = buildString {
            appendLine("TITLE: $title")
            appendLine("TEXT: $text")
            appendLine("BIG: $bigText")
            appendLine("SUB: $subText")
            appendLine("parsed.dist=${parsed.distanceMeters} fallback=$distance")
            appendLine("eta=${parsed.etaMinutes} pic=${parsed.pictogram}")
            appendLine("lastKnown=$lastKnownDistance sent=$effectiveDistance")
            appendLine("remaining=$effectiveRemaining anchor=$remainingAnchorMeters odo=$remainingAnchorOdoKm")
            appendLine("googleRemaining=${if (isGoogleMaps) NavParsing.findGoogleRemaining(subText, bigText, text) else -1} rv=${googleRemoteTexts.take(6)}")
            appendLine("shortCritical=${runCatching { extras.get("android.shortCriticalText")?.toString() }.getOrNull()}")
            appendLine("info=${runCatching { extras.get("android.infoText")?.toString() }.getOrNull()}")
            appendLine("progress=${extras.getInt("android.progress")}/${extras.getInt("android.progressMax")}")
            appendLine("segments=${runCatching { extras.get("android.progressSegments")?.toString() }.getOrNull()}")
            appendLine("EXTRAS: ${extras.keySet().joinToString { k -> "$k=${extras.get(k)}" }}")
            appendLine("hasContentView=${n.notification.contentView != null}")
        }

        val allAdvisoryTexts =
            (listOf(title, text, bigText, subText) + extraTexts + googleRemoteTexts)
        // Traffic/road advisories are Google Maps data only. Maneuver parsing
        // above still supports the other navigation providers.
        val incidents = if (isGoogleMaps) {
            (GoogleTrafficParser.lines(*allAdvisoryTexts.toTypedArray()) +
                NavParsing.incidentLines(*allAdvisoryTexts.toTypedArray()))
                .distinct().take(3)
        } else emptyList()
        ClusterRepository.navInstruction.value = NavInstruction(
            title = maneuver,
            street = street,
            distanceMeters = effectiveDistance,
            etaMinutes = effectiveEta,
            pictogram = pictogram,
            provider = n.packageName,
            remainingMeters = effectiveRemaining,
            incidents = incidents,
            speedLimitKmh = parsed.speedLimitKmh,
        )
        if (incidents.isNotEmpty()) {
            FrameLog.note("NAV INCIDENTS ${incidents.joinToString(" / ")}")
        }
        val navLogLine = "$maneuver|$effectiveDistance|$effectiveEta|$effectiveRemaining"
        if (navLogLine != lastLoggedNavLine) {
            lastLoggedNavLine = navLogLine
            FrameLog.note("NAV ${n.packageName} '$maneuver' dist=$effectiveDistance eta=$effectiveEta rem=$effectiveRemaining")
        }
        // While Google remaining is unresolved, mirror exactly what this
        // build of Maps published (fields + harvested custom-view texts)
        // into the FrameLog - one deduped line per distinct shape, so a
        // single Rides-diagnostics screenshot diagnoses the next fix.
        if (isGoogleMaps && effectiveRemaining < 0) {
            val dbgLine = "NAVDBG sub='$subText' big='$bigText' txt='$text' " +
                "rv=${googleRemoteTexts.take(8)} rvErr='$lastRemoteHarvestError' " +
                "prog=${extras.getInt("android.progress", 0)}/${extras.getInt("android.progressMax", 0)}"
            if (dbgLine != lastNavDebugLogLine) {
                lastNavDebugLogLine = dbgLine
                FrameLog.note(dbgLine.take(240))
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && sbn.key == pendingCallKey) {
            pendingCallKey = null
            pendingCallText = ""
        }
        // A caller card is held until THIS notification goes away. Dialers and
        // WhatsApp remove it when the call is answered, rejected or missed.
        if (sbn != null && sbn.key == activeCallKey) {
            activeCallKey = null
            if (sbn.key == lastPhoneKey) {
                lastPhoneKey = null
                lastPhoneText = ""
            }
            ClusterRepository.clearPhoneEvent()
            return
        }
        if (sbn?.packageName !in MAP_PACKAGES) return
        // Maps posts junk notifications too. Only the removal of the one we
        // actually accepted may clear the instruction.
        if (sbn?.key != activeKey) return
        // Maps remove+reposts its notification on every update. Clearing
        // immediately blanked the cluster text between remove and repost —
        // that is the flicker. Delay the clear so a quick repost cancels it.
        pendingClear?.let { handler.removeCallbacks(it) }
        pendingClear = Runnable {
            // Maps removes then re-posts its notification on every update. If
            // any maps notification is still live, this was only an update -
            // clearing now is what blanked the cluster. Only a genuine end of
            // navigation (no maps notification left) clears the instruction.
            val stillActive = runCatching {
                activeNotifications?.any { it.packageName in MAP_PACKAGES && it.isOngoing }
            }.getOrDefault(false) == true
            if (stillActive) {
                pendingClear = null
                return@Runnable
            }
            // Route really ended: save one ETA sample (Maps' prediction vs the
            // time it actually took) for the personal correction.
            if (navSessionActive) {
                RideStore.finishNavEtaSession(System.currentTimeMillis())
                navSessionActive = false
                navSessionStartMs = 0L
                navSessionEta = 0
            }
            ClusterRepository.navInstruction.value = null
            pendingClear = null
            lastKnownDistance = -1 // new route must not inherit the old distance
            lastDistanceAtMs = 0L
            lastEta = -1
            lastEtaAtMs = 0L
            lastRemaining = -1
            lastRemainingAtMs = 0L
            remainingAnchorMeters = -1
            remainingAnchorOdoKm = -1.0
            lastManeuver = ""
            lastPictogram = NavInstruction.STRAIGHT
            lastStreet = ""
            activeKey = null
        }.also { handler.postDelayed(it, CLEAR_GRACE_MS) }
    }

    private data class ChatMessage(val atMs: Long, val sender: String, val body: String)

    /**
     * `EXTRA_MESSAGES` is delivered as a `Bundle[]`, never as
     * `MessagingStyle.Message[]`. Casting it to the latter silently produced an
     * empty list, so the fallback `EXTRA_TEXT` (the conversation summary, i.e.
     * an older message) was shown and the newest one was lost. Read the bundles
     * directly and keep the timestamp so the newest entry can be selected.
     */
    private fun readChatMessages(extras: Bundle): List<ChatMessage> {
        val raw = runCatching {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        }.getOrNull() ?: return emptyList()
        return raw.mapNotNull { item ->
            runCatching {
                when (item) {
                    is Bundle -> {
                        val body = item.getCharSequence("text")?.toString().orEmpty()
                        if (body.isBlank()) return@runCatching null
                        @Suppress("DEPRECATION")
                        val person = item.getParcelable("sender") as? Person
                        // Person.getName() needs API 28; on 26/27 the
                        // notification title/people fallback supplies the sender.
                        val who = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            person?.name?.toString() ?: person?.uri?.toString().orEmpty()
                        } else ""
                        ChatMessage(item.getLong("timestamp", 0L), who, body)
                    }
                    is Notification.MessagingStyle.Message -> {
                        val body = item.text?.toString().orEmpty()
                        if (body.isBlank()) return@runCatching null
                        ChatMessage(item.timestamp, item.sender?.toString().orEmpty(), body)
                    }
                    else -> null
                }
            }.getOrNull()
        }
    }

    /**
     * Deliver a call held while the link was down, once linked.
     * Returns true when nothing is pending any more (delivered or expired),
     * false while still waiting for the link.
     */
    private fun flushPendingCall(): Boolean {
        val pendingKey = pendingCallKey ?: return true
        if (!ClusterRepository.telemetry.value.connected) return false
        val text = pendingCallText
        val ageMs = System.currentTimeMillis() - pendingCallAtMs
        pendingCallKey = null
        pendingCallText = ""
        if (ageMs <= 45_000L) {
            activeCallKey = pendingKey
            activeCallKeyAtMs = System.currentTimeMillis()
            lastPhoneKey = pendingKey
            lastPhoneText = text
            lastPhoneSignature = "call:$text"
            ClusterRepository.showPhoneEvent(
                true, text, PHONE_HOLD_MS, "pending-call",
                untilDismissed = true,
            )
            FrameLog.note("CALL pending delivered after ${ageMs / 1000}s")
        } else {
            FrameLog.note("CALL pending expired after ${ageMs / 1000}s")
        }
        return true
    }

    // Rechecks the held call every 2 s: posts may not arrive for a while,
    // and a ringing call must reach the dash as soon as the link is up.
    private val pendingFlushRunnable = object : Runnable {
        override fun run() {
            if (!flushPendingCall()) {
                val ageMs = System.currentTimeMillis() - pendingCallAtMs
                if (ageMs <= 45_000L) {
                    handler.postDelayed(this, 2_000L)
                } else {
                    pendingCallKey = null
                    pendingCallText = ""
                    FrameLog.note("CALL pending expired after ${ageMs / 1000}s")
                }
            }
        }
    }

    /**
     * Mirror incoming calls and chat messages to the cluster, the same way
     * TVS Connect does. Nothing is sent unless the scooter is linked and the
     * owner enabled this in Settings. Calls (0x43) and messages (0x53) use
     * their own full-screen cluster cards, leaving the navigation row alone.
     */
    private fun handlePhoneEvent(n: StatusBarNotification) {
        if (!ClusterRepository.phoneMirroring.value) {
            if (activeCallKey != null) {
                activeCallKey = null
                ClusterRepository.clearPhoneEvent()
            }
            pendingCallKey = null
            pendingCallText = ""
            return
        }
        // A call that arrived while the link was down (or still connecting)
        // is delivered now that we're linked, before handling this post.
        flushPendingCall()
        if (n.packageName == packageName) return // never echo our own notification
        val notification = n.notification ?: return
        val extras = notification.extras ?: return
        // Group summaries ("2 messages from 2 chats") must never replace the
        // per-chat cards: WhatsApp posts the summary after the real messages,
        // and mirroring it overwrites the newest sender with generic text.
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            extras.getBoolean("android.groupSummary", false)) {
            return
        }
        val category = notification.category
        val isVoipApp = n.packageName in VOIP_CALL_PACKAGES
        @Suppress("DEPRECATION")
        val messages = runCatching { extras.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull()
        val chat = readChatMessages(extras)
        // A chat-bundled notification (EXTRA_MESSAGES / MessagingStyle) is a
        // message even from a calling app: WhatsApp message bodies routinely
        // contain the word "call", which must never turn them into
        // incoming-call cards on the dash.
        val hasChatMessages = messages != null || chat.isNotEmpty()
        val isCall = !hasChatMessages &&
            (category == Notification.CATEGORY_CALL ||
                n.packageName in DIALER_PACKAGES ||
                (isVoipApp && isVoipCall(notification, extras)))
        // WhatsApp does not consistently set CATEGORY_MESSAGE or EXTRA_MESSAGES;
        // a regular WhatsApp notification is still a chat message for the cluster.
        val isWhatsApp = n.packageName.startsWith("com.whatsapp")
        val isMessage = !isCall &&
            (hasChatMessages || category == Notification.CATEGORY_MESSAGE || isWhatsApp)
        if (!isCall && !isMessage) return
        if (isCall) {
            // A second incoming call replaces the first card.
            if (activeCallKey != null && activeCallKey != n.key) {
                activeCallKey = null
                ClusterRepository.clearPhoneEvent()
            }
        } else if (activeCallKey != null) {
            // Caller cards own the phone display until the call ends. A chat
            // message must not cancel the ongoing 0x43 write loop — but a
            // stale gate (removal callback missed while the OEM froze the
            // listener) must never block messages forever: release it when
            // the call notification is no longer live, or after 90s.
            val callKey = activeCallKey!!
            val stillRinging = runCatching {
                activeNotifications?.any { it.key == callKey } == true
            }.getOrDefault(false)
            val fresh = System.currentTimeMillis() - activeCallKeyAtMs <= 90_000L
            if (stillRinging && fresh) {
                FrameLog.note("MSG suppressed: call card active")
                return
            }
            FrameLog.note("MSG stale call gate cleared ($callKey)")
            activeCallKey = null
        }

        @Suppress("DEPRECATION")
        val people = runCatching { extras.getParcelableArray(Notification.EXTRA_PEOPLE) }.getOrNull()
        val person = people?.filterIsInstance<Person>()?.firstOrNull()
        // Person.getUri()/getName() landed in API 28; minSdk is 26.
        val personInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            person?.uri?.toString() ?: person?.name?.toString()
        } else null
        val personName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            person?.name?.toString()
        } else null
        var senderForCard = ""
        val outgoingCall = isCall && isOutgoingCall(notification, extras)
        val text = if (isCall) {
            val raw = if (isVoipApp) voipCaller(extras, personInfo) else
                personName
                    ?: personInfo
                    ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            // URIs ("tel:…", contact content URIs) contain letters, which
            // used to skip the contact lookup entirely - the dash got a raw
            // number or URI fragment instead of the person's name.
            val who = callerDisplayName(raw)
            // The 0x43 frame has no direction field (the dash labels it
            // "incoming" itself), so outgoing calls carry it in the text.
            val label = if (outgoingCall) "Calling $who" else who
            PhoneEventFormat.call(label)
        } else {
            // A notification can carry several messages (two WhatsApp texts in
            // one post). EXTRA_TEXT is the conversation summary - usually the
            // older one - so select the newest entry by timestamp and index.
            val newest = chat.withIndex().maxWithOrNull(
                compareBy<IndexedValue<ChatMessage>> { it.value.atMs }.thenBy { it.index }
            )?.value
            val rawSender = newest?.sender?.takeIf { it.isNotBlank() }
                ?: personInfo
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val sender = resolveContactName(rawSender) ?: rawSender
            // App-label "senders" (literally "WhatsApp") are not senders:
            // keep them off both the 0x53 name frame and the text prefix.
            senderForCard =
                if (sender.trim().equals("WhatsApp", ignoreCase = true)) "" else sender
            val rawBody = newest?.body
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            // Android 15+ may hand us a redaction placeholder instead of the
            // message. Never print that on the dash; show a short hint and log
            // the event so the cause is visible in the frame log.
            val body = if (PhoneEventFormat.isRedactedBody(rawBody)) {
                FrameLog.note("MSG body redacted by Android for ${n.packageName}")
                "New message check phone"
            } else rawBody
            PhoneEventFormat.message(sender, body)
        }
        if (text.isBlank()) return
        // WhatsApp/Telegram location sharing posts a pin or a live-location
        // link, not a message: keep it on the phone only.
        val locationBody = chat.maxByOrNull { it.atMs }?.body ?: runCatching {
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        }.getOrNull() ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        if (com.jupiterconnect.nav.LocationShareFilter.isLocationShare(locationBody, rawTitle)) {
            FrameLog.note("MSG suppressed: location share from ${n.packageName}")
            return
        }
        // Belt-and-braces for OEMs that post summaries without the group flag:
        // "N messages from M chats" is never a real sender/body pair.
        if (!isCall && Regex("""\d+ messages? from \d+ chats?""").containsMatchIn(text)) {
            FrameLog.note("MSG summary skipped: '$text'")
            return
        }
        // Link still coming up: hold the call and deliver it on the next post
        // once connected (see flush at the top of handlePhoneEvent) instead
        // of dropping a ringing call that dialers post only once.
        if (isCall && !ClusterRepository.telemetry.value.connected) {
            pendingCallKey = n.key
            pendingCallText = text
            pendingCallAtMs = System.currentTimeMillis()
            FrameLog.note("CALL pending (link down): '$text'")
            // Posts may not arrive for a while - recheck on a timer so the
            // ringing card lands the moment the link comes up, not whenever
            // the next unrelated notification happens to post.
            handler.removeCallbacks(pendingFlushRunnable)
            handler.postDelayed(pendingFlushRunnable, 2_000L)
            return
        }
        // Only show a given key+text once so a repost cannot extend the hold.
        // A repost can keep the same key and summary text while adding a newer
        // message, so include the message timestamp - that must still display.
        val signature = if (isCall) "call:$text"
            else "msg:${chat.maxOfOrNull { it.atMs } ?: 0L}:$text"
        // A ringing repost refreshes the call gate even when deduped below.
        if (isCall && n.key == activeCallKey) {
            activeCallKeyAtMs = System.currentTimeMillis()
        }
        if (n.key == lastPhoneKey && signature == lastPhoneSignature) return
        lastPhoneKey = n.key
        lastPhoneText = text
        lastPhoneSignature = signature
        // Use the cluster's dedicated call/message cards so the turn-by-turn
        // direction row is never overwritten. Calls stay until their
        // notification is removed; messages clear after a short hold.
        if (isCall) {
            activeCallKey = n.key
            activeCallKeyAtMs = System.currentTimeMillis()
        }
        // Social counters (0x9C): WhatsApp/Facebook/Instagram messages bump
        // their cluster icon counters here - this is the differentiation
        // channel (the 0x53 card itself only has the fixed envelope).
        if (!isCall) ClusterRepository.onSocialNotification(n.packageName)
        FrameLog.note("PHONE ${if (isCall) "CALL" else "MSG"} from ${n.packageName}: '$text'")
        ClusterRepository.showPhoneEvent(
            isCall, text, PHONE_HOLD_MS, n.packageName, untilDismissed = isCall,
            senderName = senderForCard)
    }

    /**
     * WhatsApp (and other VOIP apps) do not always tag a call with CATEGORY_CALL.
     * Their incoming-call notification carries Accept/Decline/Reject actions,
     * which is a reliable signal that this is a call and not a chat message.
     */
    private fun isVoipCall(notification: Notification, extras: Bundle): Boolean {
        if (notification.category == Notification.CATEGORY_CALL) return true
        // Only call actions count. Free-text matching ("call" appears in
        // ordinary message bodies like "call me back") misclassified
        // WhatsApp messages as incoming calls on the dash.
        val actions = notification.actions?.mapNotNull { it.title?.toString() }.orEmpty()
        return actions.any { label ->
            listOf("answer", "accept", "reject", "decline", "hang up", "end call", "join")
                .any { label.contains(it, ignoreCase = true) }
        }
    }

    /**
     * Prefer the caller's name over generic labels like "Incoming voice call"
     * or the app name, which several VOIP apps put in the notification title.
     */
    private fun voipCaller(extras: Bundle, personInfo: String?): String {
        val generic = listOf("incoming", "voice call", "video call", "whatsapp",
            "ringing", "call from", "telegram", "signal", "skype", "zoom")
        val candidates = buildList {
            add(personInfo)
            add(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            add(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
            addAll(collectExtraTexts(extras).asIterable())
        }.mapNotNull { it?.trim() }.filter { it.isNotBlank() }
        return candidates.firstOrNull { c -> generic.none { c.contains(it, true) } }
            ?: candidates.firstOrNull().orEmpty()
    }

    /**
     * Outgoing (dialling) posts have no Answer/Decline actions and say
     * "Calling…"/"Dialling…" in their text. Answered incoming calls also
     * lack Answer actions by then, but their text is a timer/name - the
     * calling words are what separate the two.
     */
    private fun isOutgoingCall(notification: Notification, extras: Bundle): Boolean {
        val actions = notification.actions?.mapNotNull { it.title?.toString() }
            .orEmpty()
        val hasAnswer = actions.any { label ->
            listOf("answer", "accept", "join").any { label.contains(it, ignoreCase = true) }
        }
        if (hasAnswer) return false
        val allText = listOf(
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
        ).filterNotNull().joinToString(" ").lowercase()
        return listOf("calling", "dialing", "dialling", "outgoing")
            .any { allText.contains(it) }
    }

    /**
     * Display name for a call: saved contact name for tel:/content: URIs
     * and bare numbers, the raw label otherwise. URIs contain letters, so
     * the old "has a letter ⇒ already a name" shortcut skipped the lookup
     * and the dash showed a number fragment instead of the person.
     */
    private fun callerDisplayName(raw: String): String {
        val value = raw.trim()
        if (value.isBlank()) return value
        if (value.startsWith("tel:", ignoreCase = true)) {
            val number = value.substring(4)
            return resolveContactName(number) ?: number
        }
        if (value.startsWith("content:", ignoreCase = true)) {
            return resolveContactName(value) ?: value
        }
        val digitCount = value.count { it.isDigit() }
        return if (value.any { it.isLetter() } && digitCount < 7) value
        else resolveContactName(value) ?: value
    }

    /** Saved contact name for a number/contact URI, or null (show the raw value). */
    private fun resolveContactName(value: String): String? {
        if (value.isBlank()) return null
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED) return null
        val uri = if (value.startsWith("content:")) Uri.parse(value)
        else PhoneLookup.CONTENT_FILTER_URI.buildUpon().appendEncodedPath(value).build()
        return runCatching {
            contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(PhoneLookup.DISPLAY_NAME))
                else null
            }
        }.getOrNull()
    }

    /**
     * Google Maps Live-Update (ProgressStyle) remaining metres from the
     * progress extras, or -1. Verified on device (Maps 26.48/Android 16):
     * with Live Updates on there is no custom view and no trip text - the
     * progress extras are the route odometer in metres.
     */
    private fun googleProgressRemaining(extras: Bundle, turnDistanceMeters: Int): Int {
        val template = extras.getString("android.template").orEmpty() +
            extras.getString("androidx.core.app.extra.COMPAT_TEMPLATE").orEmpty()
        return NavParsing.progressRemainingMeters(
            template,
            extras.getInt("android.progress", 0),
            extras.getInt("android.progressMax", 0),
            turnDistanceMeters,
        )
    }

    /** First ProgressStyle remaining from any live Google notification. */
    private fun scanActiveProgressRemaining(): Int {
        val sbns = runCatching { activeNotifications?.toList() }.getOrNull()
            ?: return -1
        for (sbn in sbns) {
            if (sbn.packageName != GOOGLE_MAPS_PKG) continue
            val notif = sbn.notification ?: continue
            if (!sbn.isOngoing && notif.category != Notification.CATEGORY_NAVIGATION) continue
            val ex = notif.extras ?: continue
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val remaining = googleProgressRemaining(ex, NavParsing.findDistance(title))
            if (remaining >= 0) return remaining
        }
        return -1
    }

    /**
     * Remaining metres from ANY live Google Maps notification, plus the
     * custom-view texts harvested on the way (for the debug snapshot).
     * Covers trip-line posts that arrived while this listener was unbound
     * (OxygenOS rebinds it) and so never produced an onNotificationPosted.
     */
    private fun scanActiveGoogleRemaining(): Pair<Int, List<String>> {
        val sbns = runCatching { activeNotifications?.toList() }.getOrNull()
            ?: return -1 to emptyList()
        val remoteTexts = mutableListOf<String>()
        for (sbn in sbns) {
            if (sbn.packageName != GOOGLE_MAPS_PKG) continue
            val notif = sbn.notification ?: continue
            if (!sbn.isOngoing && notif.category != Notification.CATEGORY_NAVIGATION) continue
            val ex = notif.extras ?: continue
            val turnOnly = turnOnlyTexts(
                ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(), ex)
            val candidates = buildList {
                add(ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty())
                add(ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty())
                add(ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
                addAll(notif.actions?.mapNotNull { it.title?.toString() }.orEmpty())
                addAll(collectExtraTexts(ex).filterNot { it in turnOnly })
            }
            var found = NavParsing.findGoogleRemaining(*candidates.toTypedArray())
            if (found < 0) {
                val rv = collectRemoteViewTexts(notif, inflate = true)
                remoteTexts += rv
                if (rv.isNotEmpty()) {
                    found = NavParsing.findGoogleRemaining(
                        *(candidates + rv).toTypedArray())
                }
            }
            if (found >= 0) return found to remoteTexts.distinct()
        }
        return -1 to remoteTexts.distinct()
    }

    /**
     * Best-effort harvest of the texts inside a notification's custom
     * RemoteViews (content/big views). Newer Google Maps builds render the
     * ETA card inside a custom view, where the trip line may exist only as
     * view texts and never reach the standard extras. Reflection over the
     * RemoteViews action list; every failure path returns what we have and
     * can never crash the listener.
     */
    private fun collectRemoteViewTexts(
        notification: Notification?,
        inflate: Boolean,
    ): List<String> {
        lastRemoteHarvestError = ""
        if (notification == null) return emptyList()
        val headsUp = runCatching {
            val field = runCatching {
                notification.javaClass.getField("headsUpContentView")
            }.recoverCatching {
                notification.javaClass.getDeclaredField("headsUpContentView")
            }.getOrThrow()
            field.isAccessible = true
            field.get(notification) as? RemoteViews
        }.getOrNull()
        val fieldViews = listOfNotNull(
            runCatching { notification.contentView }.getOrNull(),
            runCatching { notification.bigContentView }.getOrNull(),
            headsUp,
        )
        // Modern Android leaves the deprecated contentView fields null for
        // builder-made notifications (the system rebuilds the views from
        // the builder instead). recoverBuilder returns the real custom
        // views - the route GMapsParser/Gadgetbridge use in production.
        val harvestContext = runCatching {
            createPackageContext(GOOGLE_MAPS_PKG, Context.CONTEXT_IGNORE_SECURITY)
        }.getOrNull() ?: this
        val recoveredViews = mutableListOf<RemoteViews>()
        runCatching {
            val builder = Notification.Builder.recoverBuilder(harvestContext, notification)
            builder.createBigContentView()?.let { recoveredViews += it }
            builder.createContentView()?.let { recoveredViews += it }
            builder.createHeadsUpContentView()?.let { recoveredViews += it }
        }.onFailure {
            if (lastRemoteHarvestError.isBlank()) {
                lastRemoteHarvestError =
                    "recover: ${it.message ?: it.javaClass.simpleName}"
            }
        }
        val views = (fieldViews + recoveredViews)
            .distinctBy { it.getPackage() to it.layoutId }
        if (views.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        for (rv in views) {
            val actions = runCatching {
                val field = RemoteViews::class.java.getDeclaredField("mActions")
                field.isAccessible = true
                field.get(rv) as? List<*>
            }.onFailure {
                if (lastRemoteHarvestError.isBlank()) {
                    lastRemoteHarvestError =
                        "mActions: ${it.message ?: it.javaClass.simpleName}"
                }
            }.getOrNull() ?: continue
            for (action in actions) {
                if (action == null) continue
                var cls: Class<*>? = action.javaClass
                while (cls != null) {
                    for (field in cls.declaredFields) {
                        val name = field.name
                        if (name != "value" && name != "mValue" &&
                            name != "text" && name != "mText"
                        ) continue
                        runCatching {
                            field.isAccessible = true
                            field.get(action)?.toString()
                        }.getOrNull()?.let { v ->
                            if (v.isNotBlank() && v.length <= 120) out += v
                        }
                    }
                    cls = cls.superclass
                }
            }
        }
        // Reflection into RemoteViews internals is hidden-API blocked on
        // recent Android releases (the live-update ETA card then never
        // reaches the extras). When reflection yields no trip distance,
        // inflate the custom view through the public API and read its
        // TextViews directly - the same route other people's apps use for
        // Maps notifications. Still fully guarded; failure = empty list.
        if (inflate && NavParsing.findGoogleRemaining(*out.toTypedArray()) < 0) {
            // GMapsParser-proven route: inflate the RemoteViews layout in
            // the Maps package context (theme set like NotificationCompat
            // does), reapply() its actions, then read the TextViews -
            // nav_time/header_text holds "17 min · 5.2 km · 7:31 pm".
            runCatching {
                val ai = packageManager.getApplicationInfo(GOOGLE_MAPS_PKG, 0)
                harvestContext.setTheme(ai.theme)
            }
            for (rv in views) {
                val texts = runCatching {
                    val inflater = harvestContext.getSystemService(
                        Context.LAYOUT_INFLATER_SERVICE) as? LayoutInflater
                    val group = inflater?.inflate(rv.layoutId, null) as? ViewGroup
                    when {
                        group != null -> {
                            rv.reapply(harvestContext, group)
                            collectViewTexts(group, harvestContext.resources)
                        }
                        rv.layoutId != 0 -> collectViewTexts(
                            rv.apply(harvestContext, FrameLayout(harvestContext)),
                            harvestContext.resources)
                        else -> emptyList()
                    }
                }.onFailure {
                    if (lastRemoteHarvestError.isBlank()) {
                        lastRemoteHarvestError =
                            "inflate: ${it.message ?: it.javaClass.simpleName}"
                    }
                }.getOrNull().orEmpty()
                out += texts
                if (NavParsing.findGoogleRemaining(*out.toTypedArray()) >= 0) break
            }
        }
        return out.filter { it.length <= 120 }.distinct()
    }

    /**
     * Every TextView/contentDescription text in an inflated view tree.
     * Maps' nav_time/header_text TextViews (the trip line) are surfaced
     * first so the remaining-distance scan sees them ahead of turn texts.
     */
    private fun collectViewTexts(root: View?, resources: Resources? = null): List<String> {
        if (root == null) return emptyList()
        val priority = mutableListOf<String>()
        val out = mutableListOf<String>()
        val stack = mutableListOf<View>(root)
        while (stack.isNotEmpty()) {
            val v = stack.removeAt(stack.lastIndex)
            val text = (v as? TextView)?.text?.toString()
            if (!text.isNullOrBlank() && text.length <= 120) {
                val entryName = if (v is TextView) runCatching {
                    if (v.id > 0) resources?.getResourceEntryName(v.id) else null
                }.getOrNull() else null
                if (entryName == "nav_time" || entryName == "header_text") {
                    priority += text
                } else {
                    out += text
                }
            }
            val desc = v.contentDescription?.toString()
            if (!desc.isNullOrBlank() && desc != text && desc.length <= 120) out += desc
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) stack += v.getChildAt(i)
            }
            if (priority.size + out.size >= 60) break
        }
        return priority + out
    }

    /**
     * Every readable string from a notification's extras, chip text first.
     * Walks nested Bundles too (extender/car bundles can bury the trip line
     * one level down, where a plain toString() would hide it).
     */
    private fun collectExtraTexts(extras: Bundle): Array<String> {
        val values = mutableListOf<String>()
        for (key in arrayOf("android.shortCriticalText", "shortCriticalText")) {
            val v = runCatching { extras.get(key)?.toString() }.getOrNull()
            if (!v.isNullOrBlank()) values += v
        }
        fun walk(bundle: Bundle, depth: Int) {
            if (depth > 3) return
            for (key in bundle.keySet()) {
                val v = runCatching { bundle.get(key) }.getOrNull() ?: continue
                when (v) {
                    is Bundle -> walk(v, depth + 1)
                    is CharSequence -> values += v.toString()
                    is Array<*> -> v.forEach { item ->
                        when (item) {
                            is Bundle -> walk(item, depth + 1)
                            is CharSequence -> values += item.toString()
                        }
                    }
                }
            }
        }
        runCatching { walk(extras, 0) }
        return values.filter { it.isNotBlank() }.distinct().toTypedArray()
    }

    /**
     * The fields that carry the next-TURN distance - the notification title and
     * the live-update chip - never the trip total. The bare-km rule in
     * [NavParsing.findGoogleRemaining] would otherwise read a "1.2 km" turn
     * distance as kilometres left, making the cluster's total-remaining field
     * flip between the turn distance and the real total.
     */
    private fun turnOnlyTexts(title: String, extras: Bundle): Set<String> = buildSet {
        add(title)
        runCatching { extras.get("android.shortCriticalText")?.toString() }
            .getOrNull()?.let { add(it) }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingClear: Runnable? = null
    // One display per notification/text/message so a repost cannot extend the
    // hold, but a newer message under the same key still shows.
    private var lastPhoneKey: String? = null
    private var lastPhoneText = ""
    private var lastPhoneSignature = ""
    // Key of the call whose 0x43 card is held until the notification is removed.
    private var activeCallKey: String? = null
    private var activeCallKeyAtMs = 0L
    // Call that arrived while the BLE link was down; delivered on the next
    // post once linked (or dropped when its notification goes away).
    private var pendingCallKey: String? = null
    private var pendingCallText = ""
    private var pendingCallAtMs = 0L
    private var lastLoggedNavLine = ""
    private var lastNavDebugLogLine = ""
    // First failure hit while harvesting custom-view texts (reflection or
    // inflation), surfaced in the NAVDBG FrameLog line for diagnosis.
    private var lastRemoteHarvestError = ""
    // Last ProgressStyle remaining value actually logged (throttles the
    // per-post progress notes to ~100 m changes via FrameLog).
    private var lastProgressLogValue = -100000
    // Last distance Maps actually published; reused when a notification omits it.
    private var lastKnownDistance: Int = -1
    private var lastDistanceAtMs: Long = 0L
    private var lastEta: Int = -1
    private var lastEtaAtMs: Long = 0L
    private var lastRemaining: Int = -1
    private var lastRemainingAtMs: Long = 0L
    // Odometer anchor used to keep Google Maps' "km left" live.
    private var remainingAnchorMeters: Int = -1
    private var remainingAnchorOdoKm: Double = -1.0
    // Key of the Maps notification we accepted; only its removal clears nav.
    private var activeKey: String? = null
    // One navigation session = one Maps ETA sample for personalisation. Rides
    // start/stop with Bluetooth; routes do not, so measuring ride duration
    // against a Maps ETA was comparing unrelated time spans.
    private var navSessionStartMs = 0L
    private var navSessionEta = 0
    private var navSessionActive = false
    // Last real turn, reused for metrics-only updates so the arrow and text
    // row do not blink between the real instruction and a bare distance.
    private var lastManeuver: String = ""
    private var lastPictogram: Int = NavInstruction.STRAIGHT
    private var lastStreet: String = ""

    companion object {
        const val GOOGLE_MAPS_PKG = "com.google.android.apps.maps"
        private const val TAG = "JupiterNav"
        private const val CLEAR_GRACE_MS = 4000L
        private const val VALUE_HOLD_MS = 60_000L
        // Long enough to read a message paged across 17-byte cluster rows.
        private const val PHONE_HOLD_MS = 12_000L
        private val DIALER_PACKAGES = setOf(
            "com.google.android.dialer", "com.android.dialer", "com.android.phone",
            "com.samsung.android.dialer", "com.samsung.android.incallui",
            "com.miui.dialer", "com.oneplus.dialer", "com.oppo.dialer",
            "com.vivo.dialer", "com.qualcomm.timeservice",
        )
        /** Apps whose incoming calls must show the same 0x43 card as dialer calls. */
        private val VOIP_CALL_PACKAGES = setOf(
            "com.whatsapp", "com.whatsapp.w4b",
            "org.telegram.messenger", "org.telegram.messenger.web",
            "org.thoughtcrime.securesms", "com.skype.raider",
            "com.microsoft.teams", "us.zoom.videomeetings",
            "com.google.android.apps.meetings", "com.discord",
        )
        private val MANEUVER_WORDS = listOf(
            "turn", "head", "continue", "keep", "merge", "fork",
            "roundabout", "exit", "u-turn", "arrive", "destination", "onto",
            "left", "right", "straight", "north", "south", "east", "west",
        )
        val MAP_PACKAGES = setOf(
            "com.google.android.apps.maps",
            // Mappls / MapmyIndia ship under several package names. All are
            // accepted: the title guard and strict whitelist still keep out
            // calls, messages and arbitrary notifications.
            "com.mappls.app",
            "com.mappls.app.pro",
            "com.mapmyindia.android.app",
            // Mappls (MapmyIndia) ships as com.mmi.maps on current Play builds.
            "com.mmi.maps",
            "com.mmi.android.mmaps",
            "org.organicmaps",
            "com.here.app.maps",
            "com.waze",
            "com.tomtom.gotcha",
        )
    }
}
