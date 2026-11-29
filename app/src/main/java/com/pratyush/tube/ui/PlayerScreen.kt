package com.pratyush.tube.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import com.pratyush.tube.sync.VideoItem

private class PlaybackTracker {
    var done: Boolean = false
    var maxSecond: Float = 0f
}

/**
 * Kid-safe player. No search, comments, share, "up next" or links.
 * [onFinished] is called exactly once with `counted = true` when the video should
 * count against today's limit (finished, reached endSeconds, or watched 60s+).
 */
@Composable
fun PlayerScreen(
    video: VideoItem,
    remaining: Int,
    randomMode: Boolean,
    onFinished: (counted: Boolean) -> Unit,
    onParentRequest: () -> Unit
) {
    val tracker = remember(video.id) { PlaybackTracker() }
    var locked by remember { mutableStateOf(false) }

    val currentOnFinished by rememberUpdatedState(onFinished)
    val finish: (Boolean) -> Unit = { counted ->
        if (!tracker.done) {
            tracker.done = true
            currentOnFinished(counted)
        }
    }
    val currentFinish by rememberUpdatedState(finish)

    val handleBack: () -> Unit = {
        val watchedSeconds = tracker.maxSecond - video.startSeconds
        currentFinish(watchedSeconds >= 60f)
    }

    // Back is ignored while the toddler lock is on, and in Random Play mode.
    BackHandler(enabled = true) {
        if (!locked && !randomMode) handleBack()
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        KidTopBar(
            remaining = remaining,
            onSecretParentTap = onParentRequest,
            leading = {
                if (!randomMode) {
                    IconButton(onClick = { if (!locked) handleBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            }
        )

        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    YouTubePlayerView(ctx).apply {
                        enableAutomaticInitialization = false
                        lifecycleOwner.lifecycle.addObserver(this)
                        // v13: Builder needs a Context. It auto-sets origin to
                        // https://<packageName>, which fixes error 152 (missing HTTP referer).
                        // Do NOT set origin to youtube.com — YouTube rejects it.
                        val options = IFramePlayerOptions.Builder(ctx)
                            .controls(1)
                            .rel(0)
                            .ivLoadPolicy(3)
                            .fullscreen(0)
                            .build()

                        val listener = object : AbstractYouTubePlayerListener() {
                            override fun onReady(youTubePlayer: YouTubePlayer) {
                                youTubePlayer.loadVideo(video.videoId, video.startSeconds.toFloat())
                            }

                            override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                                if (second > tracker.maxSecond) tracker.maxSecond = second
                                if (video.endSeconds > 0 && second >= video.endSeconds.toFloat()) {
                                    youTubePlayer.pause()
                                    currentFinish(true)
                                }
                            }

                            override fun onStateChange(
                                youTubePlayer: YouTubePlayer,
                                state: PlayerConstants.PlayerState
                            ) {
                                if (state == PlayerConstants.PlayerState.ENDED) {
                                    currentFinish(true)
                                }
                            }
                        }
                        initialize(listener, true, options)
                    }
                },
                onRelease = { playerView ->
                    lifecycleOwner.lifecycle.removeObserver(playerView)
                    playerView.release()
                }
            )

            // Invisible touch-eater while locked: taps cannot pause, scrub or open anything.
            if (locked) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                )
            }

            PadlockButton(
                locked = locked,
                onLock = { locked = true },
                onUnlock = { locked = false },
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            ChannelAvatar(label = video.title)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = video.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "PratyushTube",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Semi-transparent padlock. Tap to lock. While locked: tap it 3 times quickly
 * or hold it for 2 seconds to unlock.
 */
@Composable
private fun PadlockButton(
    locked: Boolean,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    var recentTaps by remember { mutableStateOf(listOf<Long>()) }
    val isLocked by rememberUpdatedState(locked)
    val lockCallback by rememberUpdatedState(onLock)
    val unlockCallback by rememberUpdatedState(onUnlock)

    Box(
        modifier = modifier
            .padding(8.dp)
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var released = false
                    withTimeoutOrNull(2000L) {
                        waitForUpOrCancellation()
                        released = true
                    }
                    if (!released) {
                        // Held for 2 seconds.
                        if (isLocked) unlockCallback() else lockCallback()
                        waitForUpOrCancellation()
                    } else if (!isLocked) {
                        lockCallback()
                    } else {
                        val now = System.currentTimeMillis()
                        val recent = (recentTaps + now).filter { now - it <= 1500L }
                        if (recent.size >= 3) {
                            recentTaps = emptyList()
                            unlockCallback()
                        } else {
                            recentTaps = recent
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
            contentDescription = if (locked) "Locked" else "Lock touch",
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(24.dp)
        )
    }
}
