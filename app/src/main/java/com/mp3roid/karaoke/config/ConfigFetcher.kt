package com.mp3roid.karaoke.config

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ConfigFetcher {

    // Host this JSON file yourself (e.g. GitHub Raw, Firebase, your own server)
    // and update the stream provider URLs there without rebuilding the APK.
    // Leer lassen = kein Remote-Update; es gelten die Defaults unten.
    // Beispiel: "https://raw.githubusercontent.com/<USER>/<REPO>/main/config.json"
    private const val CONFIG_URL = ""

    private const val PREFS_NAME = "karaoke_config"
    private const val KEY_PROVIDER = "stream_provider_url"
    private const val KEY_BACKUP = "backup_provider_url"
    private const val KEY_VERSION = "cipher_patch_version"

    // Sensible defaults (Invidious latest_version endpoint)
    private const val DEFAULT_PROVIDER = "https://yewtu.be/latest_version?id="
    private const val DEFAULT_BACKUP = "https://invidious.nerdvpn.de/latest_version?id="

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun providerUrl(context: Context): String =
        prefs(context).getString(KEY_PROVIDER, DEFAULT_PROVIDER) ?: DEFAULT_PROVIDER

    fun backupUrl(context: Context): String =
        prefs(context).getString(KEY_BACKUP, DEFAULT_BACKUP) ?: DEFAULT_BACKUP

    fun fetchAndUpdate(context: Context) {
        if (CONFIG_URL.isBlank()) return
        Thread {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(CONFIG_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", "mp3roid-karaoke/1.0")
                }
                if (conn.responseCode !in 200..299) {
                    Log.w("ConfigFetcher", "config fetch failed: ${conn.responseCode}")
                    return@Thread
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(text)
                val provider = json.optString("stream_provider_url", DEFAULT_PROVIDER)
                val backup = json.optString("backup_provider_url", DEFAULT_BACKUP)
                val version = json.optString("cipher_patch_version", "")
                prefs(context).edit()
                    .putString(KEY_PROVIDER, provider)
                    .putString(KEY_BACKUP, backup)
                    .putString(KEY_VERSION, version)
                    .apply()
                Log.d("ConfigFetcher", "config updated: provider=$provider backup=$backup version=$version")
            } catch (e: Exception) {
                Log.w("ConfigFetcher", "config fetch error", e)
            } finally {
                conn?.disconnect()
            }
        }.start()
    }
}