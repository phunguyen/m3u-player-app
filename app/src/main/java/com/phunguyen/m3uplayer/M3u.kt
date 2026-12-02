package com.phunguyen.m3uplayer

import java.io.Serializable

/** One playable link: a commentator (BLV) of a match, or a plain channel. */
data class Stream(
    val label: String,
    val url: String,
    val referer: String?,
    val userAgent: String?,
) : Serializable

/** Entries sharing the same group + title + time are merged into one match with several streams. */
class Match(
    val key: String,
    val title: String,
    val group: String,
    val logo: String?,
    val time: String?,
    val sortKey: Int,
) {
    val streams = ArrayList<Stream>()
}

object M3u {
    const val NO_GROUP = "Khác"
    private const val LABEL_SEP = " · "

    private val ATTR = Regex("([\\w-]+)=\"([^\"]*)\"")
    private val TIME = Regex("^(\\d{1,2}):(\\d{2})(?:\\s+(\\d{1,2})/(\\d{1,2}))?\\s+")

    fun parse(text: String): List<Match> {
        val matches = LinkedHashMap<String, Match>()
        var info: String? = null
        var referer: String? = null
        var userAgent: String? = null

        for (raw in text.lineSequence()) {
            val line = raw.trim().removePrefix("﻿").trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    info = line
                    referer = null
                    userAgent = null
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substring("#EXTVLCOPT:".length)
                    val eq = opt.indexOf('=')
                    if (eq > 0) {
                        val value = opt.substring(eq + 1).trim()
                        when (opt.substring(0, eq).trim().lowercase()) {
                            "http-referrer", "http-referer" -> referer = value
                            "http-user-agent" -> userAgent = value
                        }
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    addEntry(matches, info, line, referer, userAgent)
                    info = null
                    referer = null
                    userAgent = null
                }
            }
        }
        // sortedBy is stable: entries without a time keep their file order at the end.
        return matches.values.sortedBy { it.sortKey }
    }

    private fun addEntry(
        matches: LinkedHashMap<String, Match>,
        info: String?,
        urlLine: String,
        refererOpt: String?,
        userAgentOpt: String?,
    ) {
        var url = urlLine
        var referer = refererOpt
        var userAgent = userAgentOpt

        // "url|Referer=...&User-Agent=..." form used by some playlists.
        val bar = urlLine.indexOf('|')
        if (bar > 0) {
            url = urlLine.substring(0, bar).trim()
            for (pair in urlLine.substring(bar + 1).split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val value = pair.substring(eq + 1).trim()
                when (pair.substring(0, eq).trim().lowercase()) {
                    "referer", "referrer" -> referer = value
                    "user-agent" -> userAgent = value
                }
            }
        }
        if (!url.contains("://")) return

        val attrs = HashMap<String, String>()
        var display = ""
        if (info != null) {
            for (m in ATTR.findAll(info)) attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
            val lastQuote = info.lastIndexOf('"')
            val comma = info.indexOf(',', if (lastQuote < 0) 0 else lastQuote)
            if (comma >= 0) display = info.substring(comma + 1).trim()
        }

        var rest = display
        var time: String? = null
        var sortKey = Int.MAX_VALUE
        val t = TIME.find(display)
        if (t != null) {
            val h = t.groupValues[1].toInt()
            val min = t.groupValues[2].toInt()
            val day = t.groupValues[3].toIntOrNull() ?: 0
            val month = t.groupValues[4].toIntOrNull() ?: 0
            sortKey = (month * 31 + day) * 1440 + h * 60 + min
            time = t.value.trim()
            rest = display.substring(t.range.last + 1).trim()
        }

        val sep = rest.lastIndexOf(LABEL_SEP)
        val label = if (sep >= 0) rest.substring(sep + LABEL_SEP.length).trim() else ""
        val nameFromDisplay = if (sep >= 0) rest.substring(0, sep).trim() else rest
        val title = attrs["tvg-name"]?.trim().orEmpty()
            .ifEmpty { nameFromDisplay }
            .ifEmpty { url }
        val group = attrs["group-title"]?.trim().orEmpty().ifEmpty { NO_GROUP }
        val logo = attrs["tvg-logo"]?.trim().orEmpty().ifEmpty { null }

        val key = group + "|" + title + "|" + (time ?: "")
        val match = matches.getOrPut(key) { Match(key, title, group, logo, time, sortKey) }
        match.streams.add(
            Stream(
                label = label.ifEmpty { "Luồng " + (match.streams.size + 1) },
                url = url,
                referer = referer,
                userAgent = userAgent,
            )
        )
    }
}
