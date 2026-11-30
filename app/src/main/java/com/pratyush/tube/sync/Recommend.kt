package com.pratyush.tube.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.pratyush.tube.MainViewModel
import com.pratyush.tube.UiSettings
import com.pratyush.tube.sync.VideoItem
import com.pratyush.tube.sync.pickRandomVideo
import com.pratyush.tube.sync.rankVideos
import kotlin.random.Random

sealed interface Screen {
    data object Home : Screen
    data class Player(val video: VideoItem) : Screen
    data object Pin : Screen
    data object Parent : Screen
}

@Composable
fun PratyushTubeApp(vm: MainViewModel, kiosk: KioskController) {
    val settings by vm.settings.collectAsState()
    val videos by vm.videos.collectAsState()
    val stats by vm.watchStats.collectAsState()
    val online by vm.online.collectAsState()
    val checked by vm.checked.collectAsState()
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var lastRandomId by remember { mutableStateOf("") }

    val s = settings
    val remaining = s?.remaining ?: 0

    // Kid can't back out of the app; parents leave Pin/Parent screens back to Home.
    BackHandler(enabled = screen is Screen.Home) { }
    BackHandler(enabled = screen is Screen.Pin || screen is Screen.Parent) { screen = Screen.Home }

    // Leave the player immediately if the connection drops, or if another phone used the last video.
    LaunchedEffect(online, remaining) {
        if (screen is Screen.Player && (!online || remaining <= 0)) {
            screen = Screen.Home
        }
    }

    val enabledVideos = videos.filter { it.enabled }
    // New random order every time the child comes back to the feed; stable while it stays open.
    val feedSeed = remember(screen) { Random.nextLong() }
    val rankedVideos = rankVideos(enabledVideos, stats, feedSeed)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!checked) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        } else {
            when (val current = screen) {
                is Screen.Pin -> PinScreen(
                    correctPin = s?.pin ?: "1234",
                    onSuccess = { screen = Screen.Parent },
                    onCancel = { screen = Screen.Home }
                )

                is Screen.Parent -> ParentScreen(
                    vm = vm,
                    settings = s ?: UiSettings.EMPTY,
                    videos = videos,
                    kiosk = kiosk,
                    onClose = { screen = Screen.Home }
                )

                is Screen.Home, is Screen.Player -> {
                    if (!online || s == null || s.remaining <= 0) {
                        // Offline, Supabase unreachable, or daily limit reached.
                        NoInternetScreen(onParentRequest = { screen = Screen.Pin })
                    } else if (current is Screen.Player) {
                        PlayerScreen(
                            video = current.video,
                            remaining = s.remaining,
                            randomMode = s.random,
                            onFinished = { counted ->
                                if (counted) vm.markWatched(current.video.id) { screen = Screen.Home } else screen = Screen.Home
                            },
                            onParentRequest = { screen = Screen.Pin }
                        )
                    } else if (s.random && enabledVideos.isNotEmpty()) {
                        LaunchedEffect(Unit) {
                            val pick = pickRandomVideo(enabledVideos, stats, lastRandomId)
                            lastRandomId = pick.id
                            screen = Screen.Player(pick)
                        }
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                    } else {
                        HomeScreen(
                            videos = rankedVideos,
                            stats = stats,
                            remaining = s.remaining,
                            onPlay = { screen = Screen.Player(it) },
                            onSecretParentTap = { screen = Screen.Pin }
                        )
                    }
                }
            }
        }
    }
}
