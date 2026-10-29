package com.mrstream

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.mrstream.data.Prefs
import com.mrstream.net.ApiClient
import com.mrstream.net.ConnectionState
import com.mrstream.net.Media
import com.mrstream.net.Member
import com.mrstream.net.Quality
import com.mrstream.net.RoomState
import com.mrstream.net.ServerEvent
import com.mrstream.net.SyncClient
import com.mrstream.net.normalizeServerUrl
import com.mrstream.sync.ClockSync
import com.mrstream.sync.RebufferTracker
import com.mrstream.sync.SyncMath
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

enum class Screen { Setup, Lobby, Room }

data class UiState(
    val screen: Screen,
    val serverUrl: String,
    val displayName: String,
    val accessCode: String,
    val busy: Boolean = false,
    val error: String? = null,
    val roomId: String? = null,
    val isHost: Boolean = false,
    val connection: ConnectionState = ConnectionState.Closed,
    val members: List<Member> = emptyList(),
    val media: Media? = null,
    val roomState: RoomState = RoomState(),
    val playerError: String? = null,
    val showLibrary: Boolean = false,
    val fullscreen: Boolean = false,
    /** Quality this phone asks for (the movie may be served lower, see [Media.quality]). */
    val quality: String = Quality.ORIGINAL,
    /** Suggested lower quality after repeated stalls, or null. */
    val qualityHint: String? = null,
    /** Watching alone: a private room nobody else can join. */
    val solo: Boolean = false,
)

/**
 * Owns the player and the connection to the room. The player survives rotation
 * because it lives here rather than in the composables.
 */
@OptIn(UnstableApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val clock = ClockSync { SystemClock.elapsedRealtime() }

    private val _ui = MutableStateFlow(
        UiState(
            screen = if (prefs.serverUrl.isBlank() || prefs.displayName.isBlank()) Screen.Setup else Screen.Lobby,
            serverUrl = prefs.serverUrl,
            displayName = prefs.displayName,
            accessCode = prefs.accessCode,
            quality = prefs.quality,
        ),
    )
    val ui: StateFlow<UiState> = _ui

    val player: ExoPlayer = ExoPlayer.Builder(app)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredTextLanguages("id", "ind", "en")
                .build()
        }

    /**
     * The player handed to the on-screen controls. Pressing play, pause or seeking
     * applies locally right away and tells the room, instead of only acting locally.
     */
    val controlledPlayer: Player = object : ForwardingPlayer(player) {
        override fun play() = userPlay()
        override fun pause() = userPause()
        override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) userPlay() else userPause()
        override fun seekTo(positionMs: Long) = userSeek(positionMs)
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) = userSeek(positionMs)
        override fun seekToDefaultPosition() = userSeek(0)
        override fun seekToDefaultPosition(mediaItemIndex: Int) = userSeek(0)
        override fun seekBack() = userSeek((player.currentPosition - player.seekBackIncrement).coerceAtLeast(0))
        override fun seekForward() = userSeek(player.currentPosition + player.seekForwardIncrement)

        // Playback speed belongs to the sync engine; hide it from the controls.
        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon().remove(Player.COMMAND_SET_SPEED_AND_PITCH).build()

        override fun isCommandAvailable(command: Int): Boolean =
            command != Player.COMMAND_SET_SPEED_AND_PITCH && super.isCommandAvailable(command)
    }

    private var sync: SyncClient? = null
    private var sessionJobs: List<Job> = emptyList()
    private var roomId: String? = null
    private var roomPassword: String = ""
    private var hostToken: String? = null
    private var solo = false

    private var roomState: RoomState? = null
    private var currentMedia: Media? = null

    /** After a local action, ignore older room states until the server echoes ours. */
    private var localActionServerTime = 0L
    private var localActionUntil = 0L

    private var reportedBuffering: Boolean? = null
    private var bufferingReportJob: Job? = null

    private val rebuffers = RebufferTracker()
    private var lastPlaybackState = Player.STATE_IDLE

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                updateBufferingReport()
                if (playbackState == Player.STATE_READY) _ui.update { it.copy(playerError = null) }
                if (playbackState == Player.STATE_BUFFERING && lastPlaybackState == Player.STATE_READY &&
                    roomState?.playing == true
                ) {
                    onStall()
                }
                lastPlaybackState = playbackState
            }

            override fun onPlayerError(error: PlaybackException) {
                _ui.update { it.copy(playerError = "Gagal memutar film: ${error.errorCodeName}") }
                // Don't make the room wait for a phone that cannot play.
                reportBuffering(false)
            }
        })

        viewModelScope.launch {
            while (isActive) {
                applySync()
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    // ---- Settings & lobby ----

    fun saveSettings(serverUrl: String, displayName: String, accessCode: String) {
        val url = normalizeServerUrl(serverUrl).ifBlank { Prefs.DEFAULT_SERVER_URL }
        prefs.serverUrl = url
        prefs.displayName = displayName.trim()
        prefs.accessCode = accessCode.trim()
        _ui.update {
            it.copy(
                screen = Screen.Lobby,
                serverUrl = url,
                displayName = displayName.trim(),
                accessCode = accessCode.trim(),
                error = null,
            )
        }
    }

    fun openSettings() = _ui.update { it.copy(screen = Screen.Setup, error = null) }

    fun createRoom(password: String) {
        if (prefs.accessCode.isBlank()) {
            _ui.update { it.copy(error = "Isi kode akses server di Pengaturan untuk membuat room") }
            return
        }
        startSession(roomId = null, password = password)
    }

    /** Watch on your own: the same player and library, in a room only this phone can enter. */
    fun watchAlone() {
        if (prefs.accessCode.isBlank()) {
            _ui.update { it.copy(error = "Isi kode akses server di Pengaturan untuk nonton sendiri") }
            return
        }
        startSession(roomId = null, password = UUID.randomUUID().toString(), solo = true)
    }

    fun joinRoom(code: String, password: String) = startSession(roomId = code.trim().uppercase(), password = password)

    fun dismissError() = _ui.update { it.copy(error = null) }

    private fun startSession(roomId: String?, password: String, solo: Boolean = false) {
        closeSession()
        this.roomId = roomId
        this.solo = solo
        roomPassword = password
        hostToken = null
        val client = SyncClient(prefs.serverUrl, viewModelScope, clock) { helloMessage() }
        sync = client
        sessionJobs = listOf(
            viewModelScope.launch { client.events.collect { onEvent(it) } },
            viewModelScope.launch { client.connection.collect { c -> _ui.update { it.copy(connection = c) } } },
        )
        _ui.update { it.copy(busy = true, error = null) }
        client.start()
    }

    /** Sent on every (re)connect: create the room the first time, rejoin it afterwards. */
    private fun helloMessage(): JsonObject = buildJsonObject {
        val id = roomId
        if (id == null) {
            put("type", "create")
            put("accessCode", prefs.accessCode)
            if (solo) put("solo", true)
        } else {
            put("type", "join")
            put("roomId", id)
            hostToken?.let { put("hostToken", it) }
        }
        put("password", roomPassword)
        put("name", prefs.displayName)
        put("quality", prefs.quality)
    }

    fun leaveRoom() {
        closeSession()
        player.stop()
        player.clearMediaItems()
        currentMedia = null
        roomState = null
        _ui.update {
            it.copy(
                screen = Screen.Lobby,
                busy = false,
                roomId = null,
                isHost = false,
                members = emptyList(),
                media = null,
                roomState = RoomState(),
                playerError = null,
                showLibrary = false,
                fullscreen = false,
                qualityHint = null,
                solo = false,
                connection = ConnectionState.Closed,
            )
        }
    }

    private fun closeSession() {
        sessionJobs.forEach { it.cancel() }
        sessionJobs = emptyList()
        sync?.close()
        sync = null
        bufferingReportJob?.cancel()
        bufferingReportJob = null
        reportedBuffering = null
    }

    // ---- Server events ----

    private fun onEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.Joined -> {
                roomId = event.roomId
                event.hostToken?.let { hostToken = it }
                _ui.update {
                    // Watching alone starts by picking a movie; reconnects keep whatever is on screen.
                    val firstJoin = it.screen != Screen.Room
                    it.copy(
                        screen = Screen.Room,
                        busy = false,
                        roomId = event.roomId,
                        isHost = event.isHost,
                        solo = event.solo,
                        showLibrary = it.showLibrary || (firstJoin && event.solo && currentMedia == null),
                        error = null,
                    )
                }
                if (_ui.value.showLibrary) library.ensureLoaded()
                // The server assumes a (re)joining member is still loading; tell it where we really are.
                reportedBuffering = null
                updateBufferingReport()
            }

            is ServerEvent.State -> {
                roomState = event.state
                if (event.state.updatedAt >= localActionServerTime) localActionUntil = 0
                _ui.update { it.copy(roomState = event.state) }
                applySync()
            }

            is ServerEvent.MediaChanged -> loadMedia(event.media)

            is ServerEvent.Members -> _ui.update { it.copy(members = event.members) }

            is ServerEvent.Error -> {
                if (event.request == "create" || event.request == "join") {
                    // Wrong password, room gone, ... : stop retrying and go back to the lobby.
                    leaveRoom()
                }
                _ui.update { it.copy(error = event.message, busy = false) }
            }

            is ServerEvent.Pong -> Unit
        }
    }

    private fun loadMedia(media: Media?) {
        val previous = currentMedia
        currentMedia = media
        _ui.update { it.copy(media = media, playerError = null) }
        if (previous?.id != media?.id) {
            rebuffers.reset()
            _ui.update { it.copy(qualityHint = null) }
        }
        if (media == null) {
            player.stop()
            player.clearMediaItems()
            return
        }
        // Rejoining after a network hiccup sends the same movie again; a direct file
        // keeps working, so don't interrupt playback by reloading it.
        if (previous != null && previous.id == media.id && previous.quality == media.quality && media.kind == "progressive" &&
            player.mediaItemCount > 0 &&
            player.playerError == null
        ) {
            // The server marked us as loading again; report that we are ready.
            reportedBuffering = null
            updateBufferingReport()
            return
        }

        val item = MediaItem.Builder()
            .setUri(media.url)
            .setMediaId(media.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(media.title).build())
            .apply { if (media.kind == "hls") setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(
                media.subtitles.map { sub ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                        .setMimeType(sub.mimeType)
                        .setLanguage(sub.language)
                        .setLabel(sub.label)
                        .build()
                },
            )
            .build()

        val start = roomState?.let { SyncMath.targetPosition(it, clock.serverNow()) } ?: 0L
        reportedBuffering = null
        rebuffers.expectBuffering(SystemClock.elapsedRealtime())
        player.setPlaybackSpeed(1f)
        player.playWhenReady = false
        // Extension links may need headers (e.g. Referer); subtitles get them too.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(media.headers)
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item), start)
        player.prepare()
    }

    fun retryPlayback() {
        val media = currentMedia ?: return
        currentMedia = null
        loadMedia(media)
    }

    // ---- Keeping the player in sync ----

    private fun applySync() {
        val state = roomState ?: return
        if (currentMedia == null || player.mediaItemCount == 0 || !clock.isSynced) return
        if (SystemClock.elapsedRealtime() < localActionUntil) return

        val playbackState = player.playbackState
        if (playbackState == Player.STATE_IDLE) return

        val serverNow = clock.serverNow()
        val target = SyncMath.targetPosition(state, serverNow)
        val duration = player.duration
        if (playbackState == Player.STATE_ENDED && duration != C.TIME_UNSET && target >= duration - 1_000) return

        if (playbackState == Player.STATE_BUFFERING) {
            // Still loading (e.g. right after a seek): only make sure we start when the room plays.
            if (player.playWhenReady != state.playing) player.playWhenReady = state.playing
            return
        }

        val correction = SyncMath.correction(state, serverNow, player.currentPosition, player.playbackParameters.speed)
        correction.seekTo?.let {
            rebuffers.expectBuffering(SystemClock.elapsedRealtime())
            player.seekTo(it)
        }
        if (player.playWhenReady != correction.playWhenReady) player.playWhenReady = correction.playWhenReady
        if (player.playbackParameters.speed != correction.speed) player.setPlaybackSpeed(correction.speed)
    }

    private fun updateBufferingReport() {
        if (currentMedia == null) return
        val loading = when (player.playbackState) {
            Player.STATE_BUFFERING -> true
            Player.STATE_IDLE -> player.mediaItemCount > 0 && player.playerError == null
            else -> false
        }
        if (loading) {
            // Short blips (a quick seek) should not pause the whole room.
            if (bufferingReportJob == null && reportedBuffering != true) {
                bufferingReportJob = viewModelScope.launch {
                    delay(BUFFERING_REPORT_DELAY_MS)
                    bufferingReportJob = null
                    reportBuffering(true)
                }
            }
        } else {
            bufferingReportJob?.cancel()
            bufferingReportJob = null
            reportBuffering(false)
        }
    }

    private fun reportBuffering(buffering: Boolean) {
        if (reportedBuffering == buffering) return
        if (sync?.sendBuffering(buffering) == true) reportedBuffering = buffering
    }

    private fun canControl(): Boolean = currentMedia != null && sync != null && _ui.value.connection == ConnectionState.Connected

    private fun markLocalAction() {
        localActionServerTime = clock.serverNow()
        localActionUntil = SystemClock.elapsedRealtime() + LOCAL_ACTION_GRACE_MS
    }

    private fun userPlay() {
        if (!canControl()) return
        markLocalAction()
        player.play()
        sync?.sendControl("play", player.currentPosition)
    }

    private fun userPause() {
        if (!canControl()) return
        markLocalAction()
        player.pause()
        sync?.sendControl("pause", player.currentPosition)
    }

    private fun userSeek(positionMs: Long) {
        if (!canControl()) return
        val duration = player.duration
        val target = if (duration != C.TIME_UNSET) positionMs.coerceIn(0, duration) else positionMs.coerceAtLeast(0)
        markLocalAction()
        rebuffers.expectBuffering(SystemClock.elapsedRealtime())
        player.seekTo(target)
        sync?.sendControl("seek", target)
    }

    // ---- Quality (per phone) ----

    fun setQuality(quality: String) {
        prefs.quality = quality
        rebuffers.reset()
        _ui.update { it.copy(quality = quality, qualityHint = null) }
        // The server answers with a new stream for this phone only; loadMedia reloads it in place.
        sync?.setQuality(quality)
    }

    fun dismissQualityHint() = _ui.update { it.copy(qualityHint = null) }

    private fun onStall() {
        val media = currentMedia ?: return
        if (!rebuffers.onStall(SystemClock.elapsedRealtime())) return
        rebuffers.reset()
        Quality.lower(media.quality, media.qualities)?.let { lower -> _ui.update { it.copy(qualityHint = lower) } }
    }

    // ---- Library (host) ----

    val library = LibraryController(viewModelScope) { ApiClient(prefs.serverUrl, prefs.accessCode) }

    fun openLibrary() {
        _ui.update { it.copy(showLibrary = true) }
        library.ensureLoaded()
    }

    fun closeLibrary() = _ui.update { it.copy(showLibrary = false) }

    fun posterUrl(path: String?): String? = ApiClient(prefs.serverUrl, prefs.accessCode).posterUrl(path)

    /** [title] is shown to the room if the server cannot look the item up by id (e.g. an episode). */
    fun selectMedia(mediaId: String, title: String) {
        sync?.setMedia(mediaId, title)
        _ui.update { it.copy(showLibrary = false) }
    }

    fun setFullscreen(fullscreen: Boolean) = _ui.update { it.copy(fullscreen = fullscreen) }

    override fun onCleared() {
        closeSession()
        player.release()
    }

    private companion object {
        const val SYNC_INTERVAL_MS = 500L
        const val BUFFERING_REPORT_DELAY_MS = 600L
        const val LOCAL_ACTION_GRACE_MS = 2_000L
    }
}
