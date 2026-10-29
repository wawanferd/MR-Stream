package com.mrstream.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Plain HTTP calls to the sync server. Everything here needs the server access code. */
class ApiClient(private val serverUrl: String, private val accessCode: String) {
    private val base = serverUrl.trimEnd('/')
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // Extensions may query slow websites; the server gives up after 30 s per call.
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private suspend fun <T> call(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
        parse: DeserializationStrategy<T>,
    ): T = withContext(Dispatchers.IO) {
        val url = "$base$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val requestBody = body?.toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(url)
            .header("X-Access-Code", accessCode)
            .method(method, requestBody)
            .build()
        http.newCall(request).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (res.code == 401) throw IOException("Kode akses server salah")
            if (!res.isSuccessful) {
                // The server answers errors as {"error": "..."}.
                val message = runCatching { ProtocolJson.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }
                    .getOrNull()
                throw IOException(message ?: "Server error ${res.code}")
            }
            ProtocolJson.decodeFromString(parse, text)
        }
    }

    suspend fun library(): LibraryResponse = call("GET", "/api/library", parse = LibraryResponse.serializer())

    suspend fun browse(): BrowseResponse = call("GET", "/api/browse", parse = BrowseResponse.serializer())

    suspend fun search(query: String): SearchResponse =
        call("GET", "/api/search", mapOf("q" to query), parse = SearchResponse.serializer())

    suspend fun details(id: String): ItemDetails = call("GET", "/api/item", mapOf("id" to id), parse = ItemDetails.serializer())

    suspend fun extensions(): ExtensionsResponse = call("GET", "/api/extensions", parse = ExtensionsResponse.serializer())

    suspend fun availableExtensions(): AvailableResponse =
        call("GET", "/api/extensions/available", parse = AvailableResponse.serializer())

    suspend fun install(plugin: PluginInfo) {
        val body = buildJsonObject {
            put("repoUrl", plugin.repoUrl)
            put("internalName", plugin.internalName)
        }
        call("POST", "/api/extensions/install", body = body.toString(), parse = InstalledExtension.serializer())
    }

    suspend fun uninstall(internalName: String) {
        call("DELETE", "/api/extensions/installed", mapOf("name" to internalName), parse = OkResponse.serializer())
    }

    suspend fun addRepo(url: String) {
        call("POST", "/api/extensions/repos", body = buildJsonObject { put("url", url) }.toString(), parse = AddedRepo.serializer())
    }

    suspend fun removeRepo(url: String) {
        call("DELETE", "/api/extensions/repos", mapOf("url" to url), parse = OkResponse.serializer())
    }

    /** Server-relative poster paths go through the server (with the access code); others are absolute. */
    fun posterUrl(path: String?): String? = path?.let {
        if (it.startsWith("http")) it else "$base$it?key=${java.net.URLEncoder.encode(accessCode, "UTF-8")}"
    }

    fun posterUrl(item: LibraryItem): String? = posterUrl(item.posterUrl)
}

@kotlinx.serialization.Serializable
private data class OkResponse(val ok: Boolean = true)

@kotlinx.serialization.Serializable
private data class AddedRepo(val url: String, val name: String)

fun normalizeServerUrl(input: String): String {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return trimmed
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    // A bare domain (nonton.mrstream.my.id) is served over HTTPS by Cloudflare Tunnel; an IP,
    // host:port or single-word name (100.x.y.z:8080, minipc) is a direct connection over Tailscale.
    val host = trimmed.substringBefore('/')
    val direct = ':' in host || '.' !in host || host.all { it.isDigit() || it == '.' }
    return (if (direct) "http://" else "https://") + trimmed
}
