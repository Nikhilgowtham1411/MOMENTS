package com.moments.app

import androidx.compose.runtime.*

/**
 * Milliseconds since this appeared, advanced every frame. Used instead of Compose animations where
 * movement matters, because those stop when the phone's "remove animations" or battery saver is on.
 */
@Composable
fun rememberClock(key: Any? = Unit): State<Long> {
    val time = remember(key) { mutableLongStateOf(0L) }
    LaunchedEffect(key) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { time.longValue = it - start }
    }
    return time
}
