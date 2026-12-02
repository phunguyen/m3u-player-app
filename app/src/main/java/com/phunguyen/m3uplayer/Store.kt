package com.phunguyen.m3uplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Playlist(val name: String, val url: String)

/** Saved playlist links (SharedPreferences) and the last downloaded copy of each playlist. */
object Store {
    private const val PREFS = "m3u"
    private const val KEY_LIST = "playlists"
    private const val KEY_ACTIVE = "active"

    private val DEFAULT = Playlist("Socolive", "https://phunguyen.github.io/socolive/socolive.m3u")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun playlists(ctx: Context): MutableList<Playlist> {
        val json = prefs(ctx).getString(KEY_LIST, null) ?: return mutableListOf(DEFAULT)
        val list = mutableListOf<Playlist>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Playlist(o.getString("name"), o.getString("url")))
            }
        } catch (e: Exception) {
            return mutableListOf(DEFAULT)
        }
        return list
    }

    fun activeIndex(ctx: Context): Int = prefs(ctx).getInt(KEY_ACTIVE, 0)

    fun active(ctx: Context): Playlist? {
        val list = playlists(ctx)
        return list.getOrNull(activeIndex(ctx)) ?: list.firstOrNull()
    }

    fun save(ctx: Context, list: List<Playlist>, active: Int) {
        val arr = JSONArray()
        for (p in list) arr.put(JSONObject().put("name", p.name).put("url", p.url))
        prefs(ctx).edit()
            .putString(KEY_LIST, arr.toString())
            .putInt(KEY_ACTIVE, active.coerceIn(0, maxOf(0, list.size - 1)))
            .apply()
    }

    private fun cacheFile(ctx: Context, url: String) =
        File(ctx.filesDir, "playlist_" + Integer.toHexString(url.hashCode()) + ".m3u")

    fun readCache(ctx: Context, url: String): String? = try {
        cacheFile(ctx, url).takeIf { it.exists() }?.readText()
    } catch (e: Exception) {
        null
    }

    fun writeCache(ctx: Context, url: String, text: String) {
        try {
            cacheFile(ctx, url).writeText(text)
        } catch (e: Exception) {
            // The cache is only a fallback for offline starts.
        }
    }
}

object Net {
    /** Downloads a playlist as text. Blocking: call it off the main thread. */
    fun fetch(url: String): String {
        var target = url
        // GitHub Pages serves from a CDN cache; a changing query string forces a fresh copy.
        if (URL(url).host.endsWith("github.io")) {
            target += (if (url.contains('?')) "&" else "?") + "_t=" + System.currentTimeMillis()
        }
        val conn = URL(target).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) M3UPlayer")
            val code = conn.responseCode
            if (code >= 400) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
