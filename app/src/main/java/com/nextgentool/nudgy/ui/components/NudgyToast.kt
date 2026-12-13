package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.theme.NudgyPrimaryLight
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phase 3 (issue 3) — the shared in-app toast.
 *
 * A system `Toast` renders in the OS's dark style and its colours
 * cannot be changed on target SDK 36 (`Toast.setView` is blocked
 * from API 31), so every toast in the app goes through here instead:
 * white background + black text, pill shape, floating at the bottom
 * of the app (the host lives in [NudgyApp]'s content, so it reaches
 * every route). Prototype treatment: ink pill, white text, light-teal
 * check.
 *
 * `show` is a plain function: it works from any callback (onClick,
 * LaunchedEffect collectors, ViewModel-adjacent UI code) without a
 * Context, and a new message replaces the one on screen (the
 * auto-dismiss timer restarts with it). Durations match the system
 * Toast's: SHORT ~2s, LONG ~3.5s.
 */
object NudgyToast {

    /** How long a short toast stays on screen (system LENGTH_SHORT). */
    const val SHORT_MILLIS = 2_000L

    /** How long a long toast stays on screen (system LENGTH_LONG). */
    const val LONG_MILLIS = 3_500L

    data class Message(val text: String, val long: Boolean)

    private val _current = MutableStateFlow<Message?>(null)
    val current: StateFlow<Message?> = _current.asStateFlow()

    fun show(text: String, long: Boolean = false) {
        _current.value = Message(text, long)
    }

    fun dismiss() {
        _current.value = null
    }
}

/**
 * Renders whatever [NudgyToast.show] most recently posted, then
 * auto-dismisses it after [NudgyToast.SHORT_MILLIS] /
 * [NudgyToast.LONG_MILLIS]. Renders nothing while no message is
 * posted. Place once, at app level (see [NudgyApp]).
 */
@Composable
fun NudgyToastHost(modifier: Modifier = Modifier) {
    val message by NudgyToast.current.collectAsState()
    LaunchedEffect(message) {
        val shown = message ?: return@LaunchedEffect
        delay(if (shown.long) NudgyToast.LONG_MILLIS else NudgyToast.SHORT_MILLIS)
        NudgyToast.dismiss()
    }
    val shown = message
    if (shown != null) {
        Surface(
            color = NudgyInk,
            shape = RoundedCornerShape(999.dp),
            shadowElevation = 6.dp,
            modifier = modifier.testTag("nudgy_toast")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = NudgyIcons.Check,
                    contentDescription = null,
                    tint = NudgyPrimaryLight,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = shown.text,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

/**
 * Device findings 2026-12-13 (item 1) — collects a ViewModel's
 * one-shot deleteError flow and toasts the localized failure.
 * Delete paths used to let exceptions escape uncaught and crash
 * the app; now the row simply stays and this tells the user.
 */
@Composable
fun DeleteErrorToastEffect(deleteError: Flow<Unit>) {
    val context = LocalContext.current
    LaunchedEffect(deleteError) {
        deleteError.collect {
            NudgyToast.show(context.getString(R.string.delete_failed), long = true)
        }
    }
}
