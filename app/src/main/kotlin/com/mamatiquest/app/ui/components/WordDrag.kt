package com.mamatiquest.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChanged

/**
 * Follows a finger across a letter grid from the moment it touches down. Compose's
 * detectDragGestures only starts once the finger has moved a little, and on a quick
 * swipe that is already past the first letter, so the word was missed.
 */
suspend fun PointerInputScope.detectWordDrag(
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    onStart(down.position)
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        if (change == null || change.isConsumed) {
            onCancel()
            break
        }
        if (change.changedToUp()) {
            onMove(change.position)
            onEnd()
            break
        }
        if (change.positionChanged()) {
            onMove(change.position)
            change.consume()
        }
    }
}
