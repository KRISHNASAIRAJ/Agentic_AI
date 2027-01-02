package com.jupiterconnect.protocol

import java.util.Calendar
import kotlin.math.abs

private fun u8(b: Byte): Int = b.toInt() and 0xFF

private fun u16(b: ByteArray, at: Int): Int = (u8(b[at]) shl 8) or u8(b[at + 1])

private fun u24(b: ByteArray, at: Int): Int =
    (u8(b[at]) shl 16) or (u8(b[at + 1]) shl 8) or u8(b[at + 2])

/** Decode a 20-byte cluster frame into a fresh telemetry snapshot. */
fun decodeFrame(raw: ByteArray, current: Telemetry): Telemetry? {
    if (raw.size < 20) return null
    val start = u8(raw[0])
    if (start != 0x5A && start != 0x5B && start != 0x9B) return null
    val hex = raw.joinToString(" ") { "%02X".format(it) }
    val base = current.copy(frameCount = current.frameCount + 1, lastFrame = hex.take(8))

    return when (u8(raw[1])) {
        InboundId.SPEEDOMETER_1 -> {
            // 0x10 [12]: low 6 bits = switch action (4 = voice assist),
            // bit 6 = ignition change, bit 7 = vehicle OFF. Inverted flag.
            val ignOn = (u8(raw[12]) and 0x80) == 0
            // The cluster's trip mileage (0x19 average economy) returns to 0
            // at ignition-off and it stops sending 0x19 right after, so clear
            // the carried-over value here instead of keeping the last ride's
            // figure. The trip distance itself persists on the cluster.
            val ignOffEdge = current.ignitionOn && !ignOn
            base.copy(
                speedKmh = u8(raw[2]),
                odometerKm = u24(raw, 3) / 10.0,
                // 125-family uses the low nibble of byte 6 for the fuel level
                // (0..6). Displayed segments follow TVS Connect's mapping
                // (U507DataParser/ImageUtils: level 6 -> ic_fuel_5): the
                // cluster lights one fewer segment than the level, so a full
                // tank shows 5 of 6 segments with the top F segment dark.
                fuelBars = when (u8(raw[6]) and 0x0F) {
                    0 -> 0
                    1, 2 -> 1
                    3 -> 2
                    4 -> 3
                    5 -> 4
                    else -> 5
                },
                rpm = u16(raw, 17),
                averageSpeedKmh = u8(raw[7]),
                // Official receivers: byte8 0 = Economy, 1 = Power, anything
                // else (e.g. 0x70 at idle) leaves the previous mode untouched.
                powerMode = when (u8(raw[8])) {
                    0 -> false
                    1 -> true
                    else -> current.powerMode
                },
                clusterTopSpeedKmh = u8(raw[9]),
                throttlePosition = u8(raw[10]),
                // Illumination level is the HIGH nibble of byte 11 (official
                // receivers read it x10 as a percentage); the low nibble is
                // the ride-mode echo. Ours previously read the low nibble.
                backlightMode = (u8(raw[11]) shr 4) and 0x0F,
                ignitionOn = ignOn,
                averageFuelEconomy = if (ignOffEdge) 0 else base.averageFuelEconomy,
                instantEconomy = if (ignOffEdge) 0 else base.instantEconomy,
                zeroToSixtyRaw = u8(raw[13]),
                tripMeterKm = u24(raw, 14) / 10.0,
                // Official receivers test the LOW NIBBLE of byte 12
                // (getSplittedIntFromByte[1] == 4 for voice assist).
                switchAction = u8(raw[12]) and 0x0F,
            )
        }

        InboundId.SERVICE -> base.copy(
            fuelSensorFault = u8(raw[2]) != 0,
            vehicleState = u8(raw[3]),
            serviceDue = u8(raw[4]) != 0,
            serviceReminderCode = u8(raw[4]),
            issMode = u8(raw[6]),
            softwareVersion = u8(raw[7]),
            milBlinkCode = u8(raw[8]),
            vehicleModel = u8(raw[9]),
            milOn = (u8(raw[10]) and 0x04) != 0,
            isgBlinkCode = u8(raw[11]),
            turnIndicator = u8(raw[12]),
            connectorStatus = u8(raw[13]),
            // Dash theme 0..3 is byte 16 - device-verified 2026-12-07 while
            // the rider cycled all four themes (byte 16 stepped 0/1/2/3;
            // byte 14 stayed constant and is not the theme).
            clusterTheme = u8(raw[16]),
        )

        InboundId.ENGINE -> base.copy(
            engineLoad = u8(raw[2]),
            fuelInjectionTime = u16(raw, 3),
            manifoldPressure = u8(raw[5]),
            barometricPressureRaw = u8(raw[6]),
            intakeTempC = u8(raw[7]) - 40,
            engineTempC = u8(raw[8]) - 40,
            barometricPressure = u16(raw, 9),
            batteryVoltage = u8(raw[11]) * 0.1,
            engineRunTime = u16(raw, 12),
            distanceTravelledKm = u16(raw, 14),
            fuelInjectionVolume = u16(raw, 16),
        )

        InboundId.ECONOMY -> {
            // The cluster's trip average sometimes sends 0 (warm-up, ignition
            // transition) or a momentary uncalibrated byte. Keep the last
            // plausible 0x19 byte within the same ignition cycle instead of
            // letting a zero frame wipe the dash's mileage; a real ignition-off
            // edge in the 0x10 branch clears it for the next ride.
            val avg = u8(raw[8])
            base.copy(
                issDuration = u24(raw, 2),
                otaStatus = u8(raw[5]),
                averageFuelEconomy = if (com.jupiterconnect.session.ClusterMileage.valid(avg))
                    avg else base.averageFuelEconomy,
                instantEconomy = u8(raw[9]),
                distanceToEmptyKm = u16(raw, 11),
                issCount = u24(raw, 15),
            )
        }

        // 0x5B 0x42 carries the cluster's own BLE address at bytes 7..12.
        InboundId.CLUSTER_ADDRESS -> base.copy(
            clusterBleAddress = (7..12).joinToString("") { "%02X".format(raw[it]) }
        )

        // 0x6B is the media-key frame; byte 2 is the button code.
        InboundId.MUSIC -> base.copy(mediaKey = u8(raw[2]))

        else -> base
    }
}

/** Cluster text channel: ASCII only, 17 bytes, 0xFF terminator. */
fun sanitize(input: String): String {
    val sb = StringBuilder()
    for (c in input) {
        if (sb.length >= 17) break
        sb.append(
            when {
                c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == ' ' -> c
                // A space keeps text readable; the stock `X` substitution made
                // punctuation look like stray letters ("MomX Hello").
                else -> ' '
            },
        )
    }
    return sb.toString()
}

/**
 * 20-byte `0x5B 0x4A` mobile-data keepalive, matching the layout recovered
 * from the official TVS Connect app (see TVSRide's Keepalive.kt).
 *
 * Two details this fixes versus the earlier version, both visible on the
 * cluster:
 *  - HOUR is 12-hour (Calendar.HOUR, 0..11, with 0 rewritten to 12). Writing
 *    HOUR_OF_DAY put 14 on a cluster expecting 2, so the dash clock was wrong.
 *  - Byte 18 is ZERO, not a checksum. A checksum there makes the cluster read
 *    the keepalive as corrupt, which is what produced the flickering/glitchy
 *    nav area. The mobile-data frame carries no checksum.
 */
fun buildKeepalive(
    findMy: Boolean = false,
    batteryPct: Int = -1,
    signalBars: Int = -1,
    missedCalls: Int = 0,
    ambientTempC: Int = 0,
    overspeedLimitKm: Int = 0,
): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5B
    b[1] = OutboundId.MOBILE_DATA.toByte()
    // Byte 3 carries the over-speed threshold (TVS Connect BlePacketsProvider:
    // 721-738). Leaving it at zero keeps detection app-side: storing a limit
    // on the dash produced continuous cluster-native alerts that fought
    // navigation, while Jupiter Connect shows one 3-4 s burst and repeats it
    // every 20 s only while the rider remains above the limit.
    // Jupiter's enriched mobile-data layout: byte 2 packs cellular signal in
    // the high nibble and a phone-battery bucket (ceil(pct/25)) in the low
    // nibble. Leaving it zero made the cluster show "no signal / low battery".
    val bucket = if (batteryPct >= 0) ((batteryPct + 24) / 25).coerceIn(0, 4) else 0
    val bars = signalBars.coerceIn(0, 4)
    b[2] = ((bars shl 4) or bucket).toByte()
    b[3] = overspeedLimitKm.coerceIn(0, 80).toByte()
    // The cluster's own temperature readout is byte 4 of this frame: ambient
    // temperature + 40. Hardcoding 40 made the dash permanently show 0 C.
    b[4] = (ambientTempC + 40).coerceIn(0, 255).toByte()
    val now = Calendar.getInstance()
    val hour = now.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    b[6] = hour.toByte()
    b[7] = now.get(Calendar.MINUTE).toByte()
    b[8] = now.get(Calendar.SECOND).toByte()
    b[9] = if (now.get(Calendar.AM_PM) == Calendar.PM) 1 else 0
    // Jupiter mobile-data layout: byte 10 is the missed-call counter the
    // cluster's Social screen reads. Leaving it zero kept "0 Missed call" no
    // matter how many 0x43 call cards we sent. TVS Connect reads unread missed
    // calls from the call log and caps the wire value at 99.
    b[10] = missedCalls.coerceIn(0, 99).toByte()
    b[17] = if (findMy) 1 else 0
    b[12] = now.get(Calendar.DAY_OF_MONTH).toByte()
    b[13] = (now.get(Calendar.MONTH) + 1).toByte()
    b[14] = (now.get(Calendar.YEAR) % 100).toByte()
    // [18] stays zero - no checksum on this frame.
    b[19] = 0xFF.toByte()
    return b
}

/** Navigation control: distance/remaining big-endian, ETA as separate hour/minute bytes, pictogram, row count. */
fun buildNavControl(
    distanceMeters: Int,
    etaMinutes: Int,
    remainingMeters: Int,
    pictogram: Int,
    lines: Int = 1,
): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5A
    b[1] = OutboundId.NAVIGATION_CONTROL.toByte()
    val d = distanceMeters.coerceIn(0, 0xFFFF)
    b[2] = (d ushr 8).toByte(); b[3] = d.toByte()
    // ETA is two separate bytes - hours, then minutes within the hour -
    // not a big-endian minute count. Below 60 minutes the encodings are
    // identical (0x00, mins), which hid this until a 378-minute trip
    // displayed as a raw "378" on the cluster instead of 6h 18m.
    val eta = etaMinutes.coerceAtLeast(0)
    b[4] = (eta / 60).coerceIn(0, 0xFF).toByte()
    b[5] = (eta % 60).toByte()
    val r = remainingMeters.coerceIn(0, 0xFFFFFF)
    b[6] = (r ushr 16).toByte(); b[7] = (r ushr 8).toByte(); b[8] = r.toByte()
    b[9] = pictogram.toByte()
    // The cluster expects 2 when the instruction is longer than one 17-byte
    // text frame. Keeping it at 1 makes it render only the first fragment.
    b[10] = lines.coerceIn(1, 2).toByte()
    b[11] = 1
    b[19] = 0xFF.toByte()
    return b
}

/** Cluster backlight level 2..5 (5A F1), per RideLink PROTOCOL.md. */
fun buildBrightnessFrame(level: Int): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5A
    b[1] = 0xF1.toByte()
    b[2] = level.coerceIn(2, 5).toByte()
    b[19] = 0xFF.toByte()
    return b
}

/** Traffic screen switch: 0x78 weather, 0x79 cricket, 0x80 football. */
fun buildScreenSwitch(id: Int): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5B
    b[1] = 0x4C
    b[2] = 0
    b[3] = id.toByte()
    b[19] = 0xFF.toByte()
    return b
}

/**
 * Social unread counts shown on the cluster's social screen (0x5B 0x9C).
 *
 * Confirmed from TVS Connect 8.14.3
 * (N109U347N251DataSenderToCluster.sendMobileDataNotificationAndAlert):
 * byte 2 carries WhatsApp in the low 5 bits (caps at 31), byte 3 carries
 * Facebook in the low 4 bits (caps at 15), and byte 4 is the raw Instagram
 * count. Higher bits are zero in the original bit-string packing.
 */
fun buildSocialCounts(
    whatsapp: Int,
    facebook: Int,
    instagram: Int,
    carbonByte: Int = 0,
): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5B
    b[1] = 0x9C.toByte()
    b[2] = (whatsapp.coerceIn(0, 31) and 0x1F).toByte()
    b[3] = (facebook.coerceIn(0, 15) and 0x0F).toByte()
    b[4] = instagram.coerceIn(0, 255).toByte()
    // Byte 10 is the carbon-emission value on the U566 layout of this frame
    // (TVS Connect 8.14.3 N109U347N251DataSenderToCluster.carbonEmission):
    // the phone sends its cumulative CO2 figure here and the dash latches
    // it for its Carbon Saving card. Always written (never a stray 0 from
    // the social counters) so a WhatsApp/Facebook update cannot blank it.
    b[10] = carbonByte.coerceIn(0, 255).toByte()
    b[19] = 0xFF.toByte()
    return b
}

/**
 * Current place name on the cluster (5B 5C).
 *
 * Defensive guard: coordinate-like text (four or more digits) must never reach
 * the dash. The cluster turns the decimal point and comma into spaces, which
 * is what produced "Near 17 43159 78" on the weather screen. Rejected input is
 * sent as an empty row so any stale coordinates are cleared.
 */
/**
 * True for Google Maps plus-code text ("Q8CJP8+X6" full/short locality forms).
 * Geocoder feature names sometimes ARE the plus code for unnamed spots; the
 * rider must see the proper locality name instead, so callers fall through
 * to locality/city candidates whenever this matches.
 */
fun isPlusCodeText(text: String): Boolean {
    val alphabet = "23456789CFGHJMPQRVWX"
    return text.trim().split(Regex("\\s+")).any { raw ->
        val tok = raw.trim().uppercase()
        val plus = tok.indexOf('+')
        if (plus > 0) {
            val body = tok.substring(0, plus)
            body.length >= 4 && body.all { it in alphabet } && body.any { it.isDigit() }
        } else {
            tok.length >= 6 && tok.all { it in alphabet } && tok.any { it.isDigit() }
        }
    }
}

/**
 * Coordinate-like text: four or more digits means raw coordinates (or a
 * plot/house number string) that the dash would render as digit soup.
 * Callers must reject such names up front and fall back to a real place or
 * the fallback city - [buildLocationFrame] blanks them as a last resort, so
 * a caller that lets one through shows an empty weather place row.
 */
fun isCoordinateLikeText(text: String): Boolean = text.count(Char::isDigit) >= 4

fun buildLocationFrame(name: String): ByteArray {
    val safe = if (isCoordinateLikeText(name) || isPlusCodeText(name)) "" else name
    return buildNavText(safe, 0x5C)
}


fun buildNavText(text: String, id: Int = OutboundId.NAVIGATION_TEXT): ByteArray {
    val b = ByteArray(20)
    b[0] = 0x5B
    b[1] = id.toByte()
    val clean = sanitize(text)
    for (i in clean.indices) b[2 + i] = clean[i].code.toByte()
    b[19] = 0xFF.toByte()
    return b
}

/**
 * Legacy caller-ID sequence used by other TVS models: up to three 21-byte
 * packets in the order national number (sub 0x01), country code (0x03),
 * contact name (0x02); byte 2 is the sub-id and the text starts at byte 3.
 * This is `writeCallerInformationToCluster` in TVS Connect 8.14.3.
 *
 * The Jupiter branch is different: `writeJupiterCallerInformationToCluster`
 * sends one 20-byte `5B 43 <name> FF` frame with no sub-id byte. Use
 * [buildCallerFrame] for Jupiter; this builder is kept as a fallback for
 * A/B testing against the dash and for non-Jupiter clusters.
 */
fun buildCallerPackets(
    nationalNumber: String,
    countryCode: String? = null,
    contactName: String? = null,
): List<ByteArray> {
    val out = ArrayList<ByteArray>(3)
    if (nationalNumber.isNotBlank()) out += callerPacket(0x01, nationalNumber)
    if (!countryCode.isNullOrBlank()) out += callerPacket(0x03, countryCode)
    if (!contactName.isNullOrBlank()) out += callerPacket(0x02, contactName)
    return out
}

private fun callerPacket(subId: Int, text: String): ByteArray {
    val b = ByteArray(21)
    b[0] = 0x5B
    b[1] = OutboundId.CALLER.toByte()
    b[2] = subId.toByte()
    val clean = sanitize(text)
    for (i in clean.indices) b[3 + i] = clean[i].code.toByte()
    b[20] = 0xFF.toByte()
    return b
}

/**
 * Jupiter caller ID: one 20-byte `5B 43` frame with the saved contact name (or
 * the raw number), 0x00 padding and an 0xFF terminator. No sub-id byte.
 *
 * This is the branch the genuine Play Store app uses for Jupiter
 * (`writeJupiterCallerInformationToCluster`, TVS Connect 8.14.3). [buildCallerPackets]
 * remains available for the legacy three-packet sequence used by other models.
 */
fun buildCallerFrame(name: String): ByteArray = buildNavText(name, OutboundId.CALLER)

/**
 * Jupiter messages render on the custom text rows (0x5B 0x4C / 0x63). The
 * 0x53 SMS frame is model-gated to U388/iQube upstream and produced no visible
 * card on the rider's Jupiter 125, so [buildMessageRow] is the primary channel.
 */
fun buildMessageRow(text: String, row2: Boolean = false): ByteArray =
    buildNavText(text, if (row2) OutboundId.MESSAGE_ROW2 else OutboundId.MESSAGE_ROW1)

/**
 * Text-message card. DID 0x53 is a genuine TVS Connect ID
 * (`createSendSMSNameArray`) and makes the cluster show its own full-screen
 * message card instead of overwriting the turn-by-turn direction row.
 * Community notes say that card is model-gated to U388/iQube, so on Jupiter
 * it is sent together with the 0x4C text row; whether the card renders on the
 * 2026 Jupiter 125 still needs a dash capture.
 */
fun buildMessageFrame(text: String): ByteArray = buildNavText(text, OutboundId.SMS)
