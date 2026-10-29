package com.mrstream.net

import com.mrstream.sync.ClockSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class ConnectionState { Connecting, Connected, Reconnecting, Closed }

/**
 * WebSocket connection to the sync server. Reconnects on its own and, after every
 * (re)connect, sends the message from [hello] (create or join) and re-syncs the clock.
 */
class SyncClient(
    serverUrl: String,
    private val scope: CoroutineScope,
    val clock: ClockSync,
    private val hello: () -> JsonObject,
) {
    private val wsUrl = serverUrl.trimEnd('/').replaceFirst(Regex("^http"), "ws") + "/ws"
    private val http = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<ServerEvent> = _events

    private val _connection = MutableStateFlow(ConnectionState.Connecting)
    val connection: StateFlow<ConnectionState> = _connection

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var closed = false
    private var attempt = 0
    private var pingJob: Job? = null
    private val pingIds = AtomicInteger()

    fun start() {
        connect()
    }

    private fun connect() {
        if (closed) return
        val request = Request.Builder().url(wsUrl).build()
        socket = http.newWebSocket(request, Listener())
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (webSocket !== socket) return
            attempt = 0
            _connection.value = ConnectionState.Connected
            webSocket.send(hello().toString())
            startPinging(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = parseServerEvent(text) ?: return
            if (event is ServerEvent.Pong) {
                clock.onPong(event.clientTime, event.serverTime)
                return
            }
            _events.tryEmit(event)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = onDisconnected(webSocket)

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = onDisconnected(webSocket)
    }

    private fun onDisconnected(webSocket: WebSocket) {
        if (webSocket !== socket) return
        pingJob?.cancel()
        if (closed) {
            _connection.value = ConnectionState.Closed
            return
        }
        _connection.value = ConnectionState.Reconnecting
        val backoff = (1_000L shl attempt.coerceAtMost(4)).coerceAtMost(10_000L)
        attempt++
        scope.launch {
            delay(backoff)
            connect()
        }
    }

    /** A quick burst for a good first estimate, then a slow trickle to follow clock drift. */
    private fun startPinging(webSocket: WebSocket) {
        pingJob?.cancel()
        clock.reset()
        pingJob = scope.launch {
            var sent = 0
            while (isActive && webSocket === socket) {
                webSocket.send(
                    buildJsonObject {
                        put("type", "ping")
                        put("id", pingIds.incrementAndGet())
                        put("clientTime", clock.localNow())
                    }.toString(),
                )
                sent++
                delay(if (sent < 8) 250L else 10_000L)
            }
        }
    }

    fun send(message: JsonObject): Boolean = socket?.send(message.toString()) ?: false

    fun sendControl(action: String, positionMs: Long) = send(
        buildJsonObject {
            put("type", "control")
            put("action", action)
            put("position", positionMs)
        },
    )

    fun sendBuffering(buffering: Boolean) = send(
        buildJsonObject {
            put("type", "status")
            put("buffering", buffering)
        },
    )

    fun setMedia(mediaId: String, title: String) = send(
        buildJsonObject {
            put("type", "setMedia")
            put("mediaId", mediaId)
            put("title", title)
        },
    )

    fun setQuality(quality: String) = send(
        buildJsonObject {
            put("type", "setQuality")
            put("quality", quality)
        },
    )

    fun close() {
        closed = true
        pingJob?.cancel()
        socket?.let {
            it.send(buildJsonObject { put("type", "leave") }.toString())
            it.close(1000, "leave")
        }
        _connection.value = ConnectionState.Closed
    }
}
