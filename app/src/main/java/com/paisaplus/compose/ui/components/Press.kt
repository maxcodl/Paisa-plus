package com.paisaplus.compose.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role

/** Springy press feedback shared by every tappable card and row: shrinks while held, settles back with a small overshoot. */
fun Modifier.pressScale(source: InteractionSource, to: Float = 0.97f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, spring(dampingRatio = 0.55f, stiffness = 650f), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
}

/** [clickable] with ripple plus [pressScale]. */
fun Modifier.pressable(enabled: Boolean = true, role: Role? = null, to: Float = 0.97f, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    pressScale(src, to).clickable(src, LocalIndication.current, enabled = enabled, role = role, onClick = onClick)
}
