package com.pratyush.tube.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.FullscreenListener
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
    var enteredView by remember { mutableStateOf<View?>(null) }
    var enteredExit by remember { mutableStateOf<(() -> Unit)?>(null) }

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

    // Back: ignored while touch-locked; leaves fullscreen first; no exit in Random Play mode.
    BackHandler(enabled = true) {
        if (locked) return@BackHandler
        val exit = enteredExit
        if (enteredView != null && exit != null) {
            exit()
        } else if (!randomMode) {
            handleBack()
        }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Fullscreen = landscape + hidden system bars. Always restored when leaving.
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isFullscreen = enteredView != null
    DisposableEffect(isFullscreen) {
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            activity?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                activity?.window?.let { window ->
                    WindowCompat.getInsetsController(window, window.decorView)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(Modifier.fillMaxSize()) {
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

                            // v13: the Builder needs a Context and sets origin to https://<packageName>
                            // (fixes error 152). Do NOT set origin to youtube.com.
                            val options = IFramePlayerOptions.Builder(ctx)
                                .controls(1)
                                .rel(0)
                                .ivLoadPolicy(3)
                                .fullscreen(1)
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

                            addFullscreenListener(object : FullscreenListener {
                                override fun onEnterFullscreen(fullscreenView: View, exitFullscreen: () -> Unit) {
                                    enteredView = fullscreenView
                                    enteredExit = exitFullscreen
                                }

                                override fun onExitFullscreen() {
                                    enteredView = null
                                    enteredExit = null
                                }
                            })

                            blockExternalLinks(this)
                        }
                    },
                    onRelease = { playerView ->
                        lifecycleOwner.lifecycle.removeObserver(playerView)
                        playerView.release()
                    }
                )

                PlayerOverlays(
                    locked = locked,
                    onLock = { locked = true },
                    onUnlock = { locked = false },
                    topBlockHeight = 48.dp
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
                        text = "YouTubeLite",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        val fsView = enteredView
        if (fsView != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            (fsView.parent as? ViewGroup)?.removeView(fsView)
                            addView(
                                fsView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    },
                    onRelease = { container -> container.removeAllViews() }
                )
                PlayerOverlays(
                    locked = locked,
                    onLock = { locked = true },
                    onUnlock = { locked = false },
                    topBlockHeight = 56.dp
                )
            }
        }
    }
}

/** Invisible layers over the video: top strip blocker, toddler touch lock, padlock button. */
@Composable
private fun BoxScope.PlayerOverlays(
    locked: Boolean,
    onLock: () -> Unit,
    onUnlock: () -> Unit,
    topBlockHeight: Dp
) {
    // Swallows taps on YouTube's title link / share / "watch later" buttons at the top of the player.
    Box(
        Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .height(topBlockHeight)
            .consumeTouches()
    )
    // Toddler lock: while on, no tap can pause, scrub or open anything.
    if (locked) {
        Box(
            Modifier
                .fillMaxSize()
                .consumeTouches()
        )
    }
    PadlockButton(
        locked = locked,
        onLock = onLock,
        onUnlock = onUnlock,
        modifier = Modifier.align(Alignment.TopEnd)
    )
}

private fun Modifier.consumeTouches(): Modifier = this.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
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

/**
 * The YouTube logo / title / "Watch on YouTube" links would open the YouTube app or a browser.
 * The player page never needs to navigate after it has loaded, so every top-level navigation
 * (and every non-http link such as intent:// or vnd.youtube:) is simply blocked.
 */
private fun blockExternalLinks(root: View) {
    val webView = findWebView(root) ?: return
    webView.settings.javaScriptCanOpenWindowsAutomatically = false
    webView.settings.setSupportMultipleWindows(false)
    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            val isWeb = scheme == "http" || scheme == "https"
            return request.isForMainFrame || !isWeb
        }
    }
}

private fun findWebView(view: View): WebView? {
    if (view is WebView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val found = findWebView(view.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
