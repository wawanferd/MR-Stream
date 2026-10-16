package com.mrstream.net

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Messages exchanged with the sync server (see server/src/hub.js). */

val ProtocolJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class RoomState(
    /** True when the movie is actually running for everyone. */
    val playing: Boolean = false,
    /** What the members asked for; differs from [playing] while the room waits for someone buffering. */
    val paused: Boolean = true,
    /** Position in ms at server time [updatedAt]. */
    val position: Long = 0,
    val updatedAt: Long = 0,
    val waitingFor: List<String> = emptyList(),
)

@Serializable
data class Subtitle(
    val url: String,
    val label: String,
    val language: String? = null,
    val mimeType: String,
)

@Serializable
data class Media(
    val id: String,
    val title: String,
    val url: String,
    /** "progressive" (MP4/MKV file) or "hls". */
    val kind: String,
    val subtitles: List<Subtitle> = emptyList(),
    val durationMs: Long? = null,
    /** Quality actually served to this phone (may be lower than asked if no such copy exists). */
    val quality: String = Quality.ORIGINAL,
    /** Qualities this movie can be switched to, best first. */
    val qualities: List<String> = listOf(Quality.ORIGINAL),
)

object Quality {
    const val ORIGINAL = "original"

    /** Best first, same order as the server. */
    val ALL = listOf(ORIGINAL, "1080p", "720p", "480p")

    fun label(quality: String): String = if (quality == ORIGINAL) "Asli" else quality

    fun description(quality: String): String = when (quality) {
        ORIGINAL -> "Kualitas penuh · untuk WiFi cepat"
        "1080p" -> "±10 Mbps · ±4,5 GB/jam"
        "720p" -> "±4 Mbps · ±1,8 GB/jam"
        "480p" -> "±1,5 Mbps · ±0,7 GB/jam"
        else -> ""
    }

    /** The next lower quality this movie offers, or null if already at the lowest. */
    fun lower(current: String, available: List<String>): String? {
        val index = ALL.indexOf(current)
        return ALL.drop(index + 1).firstOrNull { it in available }
    }
}

@Serializable
data class Member(
    val id: String,
    val name: String,
    val isHost: Boolean = false,
    val buffering: Boolean = false,
    val stalled: Boolean = false,
)

@Serializable
data class LibraryItem(
    val id: String,
    val title: String,
    val year: Int? = null,
    val durationMs: Long? = null,
    val source: String,
    val posterUrl: String? = null,
)

@Serializable
data class LibraryResponse(
    val items: List<LibraryItem> = emptyList(),
    val errors: List<LibraryError> = emptyList(),
)

@Serializable
data class LibraryError(val source: String, val message: String)

sealed interface ServerEvent {
    data class Joined(val roomId: String, val memberId: String, val isHost: Boolean, val hostToken: String?) : ServerEvent
    data class State(val state: RoomState) : ServerEvent
    data class MediaChanged(val media: Media?) : ServerEvent
    data class Members(val members: List<Member>) : ServerEvent
    data class Pong(val clientTime: Long, val serverTime: Long) : ServerEvent
    data class Error(val code: String, val message: String, val request: String?) : ServerEvent
}

@Serializable
private data class JoinedDto(val roomId: String, val memberId: String, val isHost: Boolean, val hostToken: String? = null)

@Serializable
private data class StateDto(val state: RoomState)

@Serializable
private data class MediaDto(val media: Media? = null)

@Serializable
private data class MembersDto(val members: List<Member>)

@Serializable
private data class PongDto(val clientTime: Long, val serverTime: Long)

@Serializable
private data class ErrorDto(val code: String, val message: String, val request: String? = null)

fun parseServerEvent(text: String): ServerEvent? {
    val obj: JsonObject = runCatching { ProtocolJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val type = obj["type"]?.jsonPrimitive?.content ?: return null
    return runCatching {
        when (type) {
            "joined" -> ProtocolJson.decodeFromJsonElement<JoinedDto>(obj).let {
                ServerEvent.Joined(it.roomId, it.memberId, it.isHost, it.hostToken)
            }
            "state" -> ServerEvent.State(ProtocolJson.decodeFromJsonElement<StateDto>(obj).state)
            "media" -> ServerEvent.MediaChanged(ProtocolJson.decodeFromJsonElement<MediaDto>(obj).media)
            "members" -> ServerEvent.Members(ProtocolJson.decodeFromJsonElement<MembersDto>(obj).members)
            "pong" -> ProtocolJson.decodeFromJsonElement<PongDto>(obj).let { ServerEvent.Pong(it.clientTime, it.serverTime) }
            "error" -> ProtocolJson.decodeFromJsonElement<ErrorDto>(obj).let { ServerEvent.Error(it.code, it.message, it.request) }
            else -> null
        }
    }.getOrNull()
}
