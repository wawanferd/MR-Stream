package com.mrstream.data

import android.content.Context

/** Settings remembered between launches. */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("mr_stream", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server_url", "") ?: ""
        set(value) = prefs.edit().putString("server_url", value).apply()

    var displayName: String
        get() = prefs.getString("display_name", "") ?: ""
        set(value) = prefs.edit().putString("display_name", value).apply()

    /** Only needed by whoever creates rooms. */
    var accessCode: String
        get() = prefs.getString("access_code", "") ?: ""
        set(value) = prefs.edit().putString("access_code", value).apply()
}
