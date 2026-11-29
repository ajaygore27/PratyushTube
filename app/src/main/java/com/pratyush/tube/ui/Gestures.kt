package com.pratyush.tube.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput

/** Fires [onTriggered] after [taps] quick taps within [windowMs]. Invisible to the child. */
fun Modifier.secretTaps(
    taps: Int = 5,
    windowMs: Long = 3000L,
    onTriggered: () -> Unit
): Modifier = composed {
    var times by remember { mutableStateOf(listOf<Long>()) }
    val callback by rememberUpdatedState(onTriggered)
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null
    ) {
        val now = System.currentTimeMillis()
        val recent = (times + now).filter { now - it <= windowMs }
        if (recent.size >= taps) {
            times = emptyList()
            callback()
        } else {
            times = recent
        }
    }
}

/** Fires [onTriggered] once the finger has been held down for [holdMs]. */
fun Modifier.holdToTrigger(holdMs: Long, onTriggered: () -> Unit): Modifier = composed {
    val callback by rememberUpdatedState(onTriggered)
    this.pointerInput(holdMs) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var released = false
            withTimeoutOrNull(holdMs) {
                waitForUpOrCancellation()
                released = true
            }
            if (!released) {
                callback()
                waitForUpOrCancellation()
            }
        }
    }
}
