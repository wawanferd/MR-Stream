package com.mrstream

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrstream.data.Prefs
import com.mrstream.ui.LibraryScreen
import com.mrstream.ui.LobbyScreen
import com.mrstream.ui.MRStreamTheme
import com.mrstream.ui.Palette
import com.mrstream.ui.RoomScreen
import com.mrstream.ui.SetupScreen

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MRStreamTheme {
                App(viewModel)
            }
        }
    }

    /** Fullscreen = landscape without system bars. Turning the phone sideways also counts. */
    fun applyFullscreen(fullscreen: Boolean, requested: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        requestedOrientation = if (requested) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

@Composable
private fun App(viewModel: MainViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val inRoom = ui.screen == Screen.Room
    val fullscreen = inRoom && !ui.showLibrary && (ui.fullscreen || landscape)
    val activity = LocalContext.current as MainActivity

    LaunchedEffect(fullscreen, ui.fullscreen, inRoom) {
        activity.applyFullscreen(fullscreen, requested = inRoom && ui.fullscreen)
    }
    LaunchedEffect(ui.error) {
        ui.error?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissError()
        }
    }
    val libraryState by viewModel.library.state.collectAsStateWithLifecycle()
    LaunchedEffect(libraryState.message) {
        libraryState.message?.let {
            viewModel.library.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background),
    ) {
        when (ui.screen) {
            Screen.Setup -> SetupScreen(
                serverUrl = ui.serverUrl,
                displayName = ui.displayName,
                accessCode = ui.accessCode,
                defaultServerUrl = Prefs.DEFAULT_SERVER_URL,
                onSave = viewModel::saveSettings,
            )

            Screen.Lobby -> LobbyScreen(
                displayName = ui.displayName,
                busy = ui.busy,
                onJoin = viewModel::joinRoom,
                onCreate = viewModel::createRoom,
                onSolo = viewModel::watchAlone,
                onSettings = viewModel::openSettings,
            )

            Screen.Room -> {
                BackHandler {
                    when {
                        ui.showLibrary -> viewModel.closeLibrary()
                        ui.fullscreen -> viewModel.setFullscreen(false)
                        else -> viewModel.leaveRoom()
                    }
                }
                RoomScreen(
                    ui = ui,
                    player = viewModel.controlledPlayer,
                    fullscreen = fullscreen,
                    onFullscreen = viewModel::setFullscreen,
                    onLeave = viewModel::leaveRoom,
                    onPickMovie = viewModel::openLibrary,
                    onRetry = viewModel::retryPlayback,
                    onQuality = viewModel::setQuality,
                    onDismissQualityHint = viewModel::dismissQualityHint,
                )
                if (ui.showLibrary) {
                    LibraryScreen(
                        state = libraryState,
                        library = viewModel.library,
                        posterUrl = viewModel::posterUrl,
                        onPlay = viewModel::selectMedia,
                        onClose = viewModel::closeLibrary,
                    )
                }
            }
        }

        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )
    }
}
