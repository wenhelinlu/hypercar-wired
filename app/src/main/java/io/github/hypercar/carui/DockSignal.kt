package io.github.hypercar.carui

internal data class DockSignal(
    val level: Int,
    val label: String,
    val dataActive: Boolean = false,
) {
    companion object {
        val Unavailable = DockSignal(0, "?")
    }
}

private val miuiLevel = Regex("""\bmiuiLevel\s*=\s*(\d+)""")
private val androidLevel = Regex("""\blevel\s*=\s*(\d+)""")
private val networkType = Regex("""\bmNetworkType\s*=\s*([A-Z0-9_]+)""")
private val primaryRadio = Regex("""\bprimary\s*=\s*CellSignalStrength(\w+)""")
private val radioBlock = Regex("""\bCellSignalStrength(\w+)\s*:""")
private val phoneIdMarker = Regex("""Phone Id\s*=\s*\d+""")
private val dataConnected = Regex("""\bmDataConnectionState\s*=\s*2\b""")

private fun activeStrength(strength: String, primary: String?, type: String?): String? {
    val blocks = radioBlock.findAll(strength).toList()
    if (blocks.isEmpty()) return strength // Single level on older vendor builds.
    val radio = primary ?: when (type) {
        "NR" -> "Nr"
        "LTE", "LTE_CA" -> "Lte"
        "HSPAP", "HSPA", "HSDPA", "HSUPA", "UMTS" -> "Wcdma"
        "TD_SCDMA" -> "Tdscdma"
        "EVDO", "EVDO_0", "EVDO_A", "EVDO_B", "CDMA" -> "Cdma"
        "EDGE", "GPRS", "GSM" -> "Gsm"
        else -> blocks.singleOrNull()?.groupValues?.get(1) ?: return null
    }
    val index = blocks.indexOfFirst { it.groupValues[1].equals(radio, ignoreCase = true) }
    if (index < 0) return null
    return strength.substring(blocks[index].range.first, blocks.getOrNull(index + 1)?.range?.first ?: strength.length)
}

private fun parseSlot(slot: String): DockSignal? {
    val start = slot.indexOf("mSignalStrength")
    if (start < 0) return null
    val line = slot.substring(start).substringBefore('\n')
    val primary = primaryRadio.find(line)?.groupValues?.get(1)
    // HyperOS may report UNKNOWN for the physical channel while the primary
    // signal block still identifies NR/LTE. Never infer a label from another SIM.
    val type = networkType.find(slot)?.groupValues?.get(1)?.takeUnless { it == "UNKNOWN" }
        ?: when (primary) {
            "Nr" -> "NR"
            "Lte" -> "LTE"
            else -> null
        }
    val strength = activeStrength(line, primary, type) ?: return null
    val match = miuiLevel.find(strength) ?: androidLevel.find(strength) ?: return null
    val level = match.groupValues[1].toIntOrNull()?.coerceIn(0, 4) ?: return null
    val label = if (level == 0) "" else when (type) {
        "NR" -> "5G"
        "LTE", "LTE_CA" -> "4G"
        "HSPAP", "HSPA", "HSDPA", "HSUPA", "UMTS", "TD_SCDMA", "EVDO", "EVDO_0", "EVDO_A", "EVDO_B" -> "3G"
        "EDGE", "GPRS", "GSM", "CDMA" -> "2G"
        else -> "?"
    }
    return DockSignal(level, label, dataActive = dataConnected.containsMatchIn(slot))
}

// One dump replaces both fields. Missing telemetry is distinct from a known zero signal.
internal fun parseDockSignal(raw: String): DockSignal {
    // A second SIM may have a network type even when the first one has none.
    val start = raw.indexOf("mSignalStrength")
    if (start < 0) return DockSignal.Unavailable
    val next = raw.indexOf("mSignalStrength", start + 1)
    val slot = if (next < 0) raw else raw.substring(0, next)
    return parseSlot(slot)?.copy(dataActive = false) ?: DockSignal.Unavailable
}

/** Parses up to 2 SIM slots (e.g. Phone Id=0 and Phone Id=1) for the CarPlay Dock status bar. */
internal fun parseDockSignals(raw: String): List<DockSignal> {
    if (raw.isBlank()) return listOf(DockSignal.Unavailable)
    val phoneStarts = phoneIdMarker.findAll(raw).map { it.range.first }.toList()
    val chunks = if (phoneStarts.isNotEmpty()) {
        phoneStarts.indices.map { i ->
            val end = phoneStarts.getOrNull(i + 1) ?: raw.length
            raw.substring(phoneStarts[i], end)
        }
    } else {
        val sigStarts = Regex("mSignalStrength").findAll(raw).map { it.range.first }.toList()
        sigStarts.indices.map { i ->
            val end = sigStarts.getOrNull(i + 1) ?: raw.length
            raw.substring(sigStarts[i], end)
        }
    }
    val parsed = chunks.mapNotNull(::parseSlot).take(2)
    return if (parsed.isEmpty()) listOf(DockSignal.Unavailable) else parsed
}
