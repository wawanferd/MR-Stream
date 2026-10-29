package com.mrstream.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.mrstream.BuildConfig
import com.mrstream.net.normalizeServerUrl

/** Settings remembered between launches. */
class Prefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("mr_stream", Context.MODE_PRIVATE)

    /**
     * Server the app talks to. Until the user types another one this follows the address built into
     * the APK, so a new APK with a new default domain also moves existing installs over.
     */
    var serverUrl: String
        get() = prefs.getString("server_url", "").orEmpty().ifBlank { DEFAULT_SERVER_URL }
        set(value) {
            val stored = if (value == DEFAULT_SERVER_URL) "" else value
            prefs.edit().putString("server_url", stored).apply()
        }

    /** Defaults to the phone's own name (e.g. "POCO X6 Pro") so a fresh install can watch right away. */
    var displayName: String
        get() = prefs.getString("display_name", "").orEmpty().ifBlank { deviceName() }
        set(value) = prefs.edit().putString("display_name", value).apply()

    /** Video quality this phone asks for; each member of a room chooses their own. */
    var quality: String
        get() = prefs.getString("quality", "original") ?: "original"
        set(value) = prefs.edit().putString("quality", value).apply()

    /** Only needed by whoever creates rooms. */
    var accessCode: String
        get() = prefs.getString("access_code", "") ?: ""
        set(value) = prefs.edit().putString("access_code", value).apply()

    private fun deviceName(): String {
        val name = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        return (name?.trim()?.takeIf { it.isNotEmpty() } ?: Build.MODEL.orEmpty()).take(32)
    }

    companion object {
        /** Set at build time: MRSTREAM_SERVER_URL in android/gradle.properties or the GitHub Actions variable. */
        val DEFAULT_SERVER_URL: String = normalizeServerUrl(BuildConfig.DEFAULT_SERVER_URL)
    }
}
