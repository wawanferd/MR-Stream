package com.mrstream.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Plain HTTP calls to the sync server. */
class ApiClient(private val serverUrl: String, private val accessCode: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun library(): LibraryResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${serverUrl.trimEnd('/')}/api/library")
            .header("X-Access-Code", accessCode)
            .build()
        http.newCall(request).execute().use { res ->
            when {
                res.code == 401 -> throw IOException("Kode akses server salah")
                !res.isSuccessful -> throw IOException("Server error ${res.code}")
                else -> ProtocolJson.decodeFromString(LibraryResponse.serializer(), res.body!!.string())
            }
        }
    }

    /** Server-relative poster paths go through the server (with the access code), R2 posters are absolute. */
    fun posterUrl(item: LibraryItem): String? = item.posterUrl?.let {
        if (it.startsWith("http")) it else "${serverUrl.trimEnd('/')}$it?key=${java.net.URLEncoder.encode(accessCode, "UTF-8")}"
    }
}

fun normalizeServerUrl(input: String): String {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return trimmed
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
}
