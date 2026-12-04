package com.subspace.stickercreator.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback

/** Where dragged projects can be dropped: a folder, the top level (null), or a new folder. */
data class DropTarget(val folder: String?, val newFolder: Boolean = false)

/** The projects being dragged on the home screen, the finger's position and what is under it. */
@Stable
class DragState {
    /** Dir names of the dragged projects; empty = no drag. */
    var ids by mutableStateOf<List<String>>(emptyList())
        private set
    var thumb by mutableStateOf<Bitmap?>(null)
        private set
    /** Finger position, in window coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var hover by mutableStateOf<DropTarget?>(null)
        private set
    val active get() = ids.isNotEmpty()

    // several places can stand for the same target (folder tile + drop bar chip): keyed by slot
    private val targets = HashMap<String, Pair<DropTarget, Rect>>()

    fun register(slot: String, target: DropTarget, bounds: Rect) { targets[slot] = target to bounds }
    fun unregister(slot: String) { targets.remove(slot) }

    fun start(ids: List<String>, thumb: Bitmap?) { this.ids = ids; this.thumb = thumb; hover = null }

    fun moveTo(p: Offset) {
        pointer = p
        hover = targets.values.firstOrNull { it.second.contains(p) }?.first
    }

    fun end() { ids = emptyList(); thumb = null; hover = null }
}

/** Makes this element a drop target for [state] (its bounds are tracked while it is shown). */
fun Modifier.dropTarget(state: DragState, slot: String, target: DropTarget): Modifier = composed {
    DisposableEffect(slot) { onDispose { state.unregister(slot) } }
    onGloballyPositioned { state.register(slot, target, it.boundsInWindow()) }
}

/**
 * Held long enough = [onLongPress] (right away, while the finger is still down). Then: release
 * without moving = [onRelease]; move = drag ([onDragStart], [onDrag] with the finger in window
 * coordinates), release = [onDrop]. A drag that is cut off (e.g. the element leaves the screen)
 * ends with [onCancel]. Place it after `clickable`: it consumes the gesture after the long
 * press, so no click follows.
 */
fun Modifier.longPressDrag(
    key: Any,
    onLongPress: () -> Unit,
    onRelease: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val origin = remember { mutableStateOf(Offset.Zero) }
    val longPress by rememberUpdatedState(onLongPress)
    val release by rememberUpdatedState(onRelease)
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    val cancel by rememberUpdatedState(onCancel)
    onGloballyPositioned { origin.value = it.positionInWindow() }
        .pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val lp = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                lp.consume()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                longPress()
                var moved = false
                var released = false
                var total = Offset.Zero
                try {
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == lp.id } ?: break
                        if (!ch.pressed) { ch.consume(); released = true; break }
                        total += ch.positionChange()
                        ch.consume()
                        if (!moved && total.getDistance() > viewConfiguration.touchSlop) { moved = true; start() }
                        if (moved) drag(origin.value + ch.position)
                    }
                } finally {
                    when {
                        moved && released -> drop()
                        moved -> cancel()
                        released -> release()
                    }
                }
            }
        }
}
