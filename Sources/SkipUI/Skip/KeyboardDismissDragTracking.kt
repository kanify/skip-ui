// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/// Whether a finger is dragging on a scroll container that dismisses the keyboard on scroll.
///
/// Compose dispatches more than finger drags to nested scroll connections with
/// `NestedScrollSource.UserInput` (formerly `Drag`): the scroll that brings a newly focused
/// text field into view when the keyboard opens, and the scroll that keeps the focused field
/// visible when the keyboard insets shrink the viewport, both arrive with that source. Without
/// this tracker the keyboard-dismissing connection treated those as the user dragging the page
/// and hid the keyboard it had just shown. The connection now dismisses only while
/// `isDragging` is true.
///
/// - Seealso: `KeyboardDismissingNestedScrollConnection`, `Modifier.keyboardDismissDragTracking(_:)`
class KeyboardDismissDragTracker {
    /// True once a pressed pointer on the container has moved half the touch slop from where it
    /// went down, until every pointer is up or the gesture is cancelled. A scroll gesture cannot
    /// start before the full touch slop, so this is always set before the first drag scroll.
    var isDragging: Boolean = false
        internal set

    /// Runs of scrolls ignored because no finger was dragging. One run is one burst of
    /// programmatic scroll frames; it is counted, and logged, once.
    var ignoredRuns: Int = 0
        private set

    private var lastIgnoredAtMillis: Long = Long.MIN_VALUE

    /// Note a scroll that would have dismissed the keyboard before this tracker existed. Logs
    /// once per run (frames closer than half a second apart belong to one run), so a bring-into-
    /// view animation logs one line rather than one per frame.
    fun noteIgnoredScroll() {
        val now = android.os.SystemClock.uptimeMillis()
        val isNewRun = lastIgnoredAtMillis == Long.MIN_VALUE || now - lastIgnoredAtMillis > 500L
        lastIgnoredAtMillis = now
        if (isNewRun) {
            ignoredRuns += 1
            android.util.Log.i("SkipUI", "scrollDismissesKeyboard: kept the keyboard through a scroll with no finger dragging (run $ignoredRuns)")
        }
    }
}

/// Watch the pointers on this node, without consuming them or taking them from siblings, and
/// keep `tracker.isDragging` up to date.
public fun Modifier.keyboardDismissDragTracking(tracker: KeyboardDismissDragTracker): Modifier {
    return this then KeyboardDismissDragTrackingElement(tracker)
}

private class KeyboardDismissDragTrackingElement(val tracker: KeyboardDismissDragTracker) : ModifierNodeElement<KeyboardDismissDragTrackingNode>() {
    override fun equals(other: Any?): Boolean {
        return other is KeyboardDismissDragTrackingElement && other.tracker === tracker
    }

    override fun hashCode(): Int {
        return System.identityHashCode(tracker)
    }

    override fun create(): KeyboardDismissDragTrackingNode {
        return KeyboardDismissDragTrackingNode(tracker)
    }

    override fun update(node: KeyboardDismissDragTrackingNode) {
        if (node.tracker !== tracker) {
            node.reset()
            node.tracker = tracker
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keyboardDismissDragTracking"
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class KeyboardDismissDragTrackingNode(var tracker: KeyboardDismissDragTracker) : Modifier.Node(), PointerInputModifierNode, CompositionLocalConsumerModifierNode {
    private var downId: PointerId? = null
    private var downPosition: Offset = Offset.Zero

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // Observe on the Initial pass, before any descendant (the scrollable itself included)
        // sees or consumes the event, so the flag is set before the scroll it leads to.
        if (pass != PointerEventPass.Initial) {
            return
        }
        val changes = pointerEvent.changes
        val tracked = downId?.let { id -> changes.firstOrNull { it.id == id && it.pressed } }
        if (tracked == null) {
            val pressed = changes.firstOrNull { it.pressed }
            if (pressed == null) {
                reset()
            } else {
                // A new gesture, or the tracked finger lifted while another stays down: measure
                // from the pointer that is down now.
                downId = pressed.id
                downPosition = pressed.position
            }
            return
        }
        if (!tracker.isDragging) {
            val threshold = currentValueOf(LocalViewConfiguration).touchSlop / 2f
            val dx = abs(tracked.position.x - downPosition.x)
            val dy = abs(tracked.position.y - downPosition.y)
            if (dx >= threshold || dy >= threshold) {
                tracker.isDragging = true
            }
        }
    }

    override fun onCancelPointerInput() {
        reset()
    }

    override fun onDetach() {
        reset()
    }

    override fun sharePointerInputWithSiblings(): Boolean {
        return true
    }

    fun reset() {
        downId = null
        downPosition = Offset.Zero
        tracker.isDragging = false
    }
}
