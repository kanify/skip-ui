// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/// Whether a finger is dragging a scroll container that dismisses the keyboard on scroll.
///
/// Compose dispatches more than finger drags to nested scroll connections with
/// `NestedScrollSource.UserInput` (formerly `Drag`): the scroll that brings a newly focused
/// text field into view when the keyboard opens, and the scroll that keeps the focused field
/// visible when the keyboard insets shrink the viewport, both arrive with that source. Without
/// this tracker the keyboard-dismissing connection treated those as the user dragging the page
/// and hid the keyboard it had just shown. The connection now dismisses only while
/// `isDragging` is true.
///
/// `isDragging` is true in two cases:
/// - During a gesture that began with the keyboard already visible (read once, when the
///   gesture's first pointer goes down), a descendant consumed a move of a pressed touch or stylus
///   pointer within the long-press timeout of the last time the measurement restarted. That is the
///   scrollable taking the drag (it consumes once it crosses its touch slop). A long press cannot
///   get there: Compose's long-press detection is cancelled by a consumed move, so a field that a
///   long press focuses saw no consumed move before the timeout, and a selection drag after the
///   long press comes too late to count. A tap consumes no move. So neither a tap nor a long press
///   on a field, nor a gesture that began with the keyboard down, can let a bring-into-view
///   dismiss the keyboard. A pointer going down, or a pointer lifting while others stay down,
///   restarts the measurement (and clears the flag this node set).
/// - The last pointer lifted after such a drag, and the scroll that drag started has not ended
///   yet. The scrollable queues its drag deltas and runs them in a coroutine after the pointer
///   event, so the deltas of a quick flick can reach the connection after the lift. This lasts
///   until the connection's `onPreFling` (which runs after the last drag delta, also for a
///   cancelled drag), a new pointer going down, or `scrollEndGraceMillis` after the lift,
///   whichever comes first.
///
/// A finger that rests for longer than the long-press timeout and then drags still scrolls, but
/// that gesture does not dismiss the keyboard; the next drag does.
///
/// A mouse wheel, a trackpad or the keyboard scrolls with no pressed pointer (`Wheel` and `Drag`
/// share `UserInput`'s value in Compose 1.11), so those scrolls no longer dismiss the keyboard.
/// Mouse pointers are not counted as dragging: the scrollable does not drag on a mouse.
///
/// - Seealso: `KeyboardDismissingNestedScrollConnection`, `Modifier.keyboardDismissDragTracking(_:)`
class KeyboardDismissDragTracker {
    internal var pointerDragging: Boolean = false
    internal var scrollEndDeadlineMillis: Long = 0L

    val isDragging: Boolean
        get() = pointerDragging || (scrollEndDeadlineMillis != 0L && android.os.SystemClock.uptimeMillis() <= scrollEndDeadlineMillis)

    /// Runs of scrolls ignored because no finger was dragging. One run is one burst of
    /// programmatic scroll frames; it is counted, and logged, once.
    var ignoredRuns: Int = 0
        private set

    private var lastIgnoredAtMillis: Long = Long.MIN_VALUE

    /// The scroll a drag started has ended: called from the connection's `onPreFling`.
    fun scrollEnded() {
        scrollEndDeadlineMillis = 0L
    }

    internal fun awaitScrollEnd() {
        scrollEndDeadlineMillis = android.os.SystemClock.uptimeMillis() + scrollEndGraceMillis
    }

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

    companion object {
        /// The longest a lifted drag keeps dismissing while its queued deltas run. The deltas run
        /// within a frame or two of the lift and `onPreFling` normally ends this sooner.
        const val scrollEndGraceMillis: Long = 300L
    }
}

/// Watch the pointers on this node, without consuming them, and
/// keep `tracker` up to date. Put it on the scrolling node itself, before the scrollable in the
/// modifier chain, so it sees each move before the scrollable does and its hit area is exactly
/// the scrollable's. Does nothing when `tracker` is nil.
public fun Modifier.keyboardDismissDragTracking(tracker: KeyboardDismissDragTracker?): Modifier {
    if (tracker == null) {
        return this
    }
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
            // Clear only what the node set on the old tracker: another node may share it.
            node.clearOwnPointerState()
            node.tracker = tracker
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keyboardDismissDragTracking"
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class KeyboardDismissDragTrackingNode(var tracker: KeyboardDismissDragTracker) : Modifier.Node(), PointerInputModifierNode, CompositionLocalConsumerModifierNode {
    /// The keyboard was visible when this gesture's first pointer went down. Read once per gesture
    /// and kept until every pointer is up, also across a second pointer going down.
    private var keyboardVisibleAtGestureStart = false
    /// Uptime of the last measurement restart: the first down, or a later pointer going down or up.
    private var measureStartMillis = 0L
    /// A descendant consumed a move of a pressed pointer since the measurement restarted.
    private var sawConsumedMove = false
    /// This node set the shared tracker's `pointerDragging` since the measurement restarted.
    private var setPointerDragging = false

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val changes = pointerEvent.changes
        if (pass == PointerEventPass.Initial) {
            val wentDown = changes.firstOrNull { it.pressed && !it.previousPressed }
            if (wentDown != null) {
                if (changes.none { it.previousPressed }) {
                    // The gesture's first pointer: the only keyboard reading for this gesture.
                    keyboardVisibleAtGestureStart = isKeyboardVisible()
                }
                // A new pointer ends any after-lift window, so a tap right after a drag is a tap.
                tracker.scrollEnded()
                restartMeasurement(wentDown.uptimeMillis)
            } else {
                val lifted = changes.firstOrNull { it.previousPressed && !it.pressed }
                if (lifted != null && changes.any { it.pressed }) {
                    // A pointer lifted while others stay down: a second finger's tap must not leave
                    // the flag set for the rest of the gesture.
                    restartMeasurement(lifted.uptimeMillis)
                }
            }
        } else if (pass == PointerEventPass.Final) {
            // Final pass: after the scrollable has handled the event on the Main pass, and before
            // the drag deltas it queued reach the connection.
            val longPressTimeoutMillis = currentValueOf(LocalViewConfiguration).longPressTimeoutMillis
            for (change in changes) {
                if (!change.pressed || change.type == PointerType.Mouse || !change.isConsumed || change.positionChangeIgnoreConsumed() == Offset.Zero) {
                    continue
                }
                sawConsumedMove = true
                if (keyboardVisibleAtGestureStart && !setPointerDragging && change.uptimeMillis - measureStartMillis <= longPressTimeoutMillis) {
                    tracker.pointerDragging = true
                    setPointerDragging = true
                }
            }
            if (changes.none { it.pressed }) {
                // The last pointer lifted. A drag the scrollable took may still have deltas queued:
                // keep accepting them until its scroll ends. Anything else ends here.
                val wasScrollDrag = setPointerDragging && sawConsumedMove
                clearOwnPointerState()
                if (wasScrollDrag) {
                    tracker.awaitScrollEnd()
                }
            }
        }
    }

    override fun onCancelPointerInput() {
        // The scrollable is cancelled with us and still stops its drag (and runs its queued
        // deltas), so a cancelled scroll drag of this node waits for its scroll to end like a
        // lift does. Otherwise clear only what this node set: another node sharing the tracker
        // may have opened the after-lift window, and a cancel here must not wipe it.
        val wasScrollDrag = setPointerDragging && sawConsumedMove
        clearOwnPointerState()
        if (wasScrollDrag) {
            tracker.awaitScrollEnd()
        }
    }

    override fun onDetach() {
        clearOwnPointerState()
    }

    // Not shared with siblings: this node sits on the scrolling node, whose scrollable already
    // hit-tests the same area without sharing, so hit testing is exactly what it was.
    override fun sharePointerInputWithSiblings(): Boolean {
        return false
    }

    private fun restartMeasurement(atMillis: Long) {
        if (setPointerDragging) {
            tracker.pointerDragging = false
        }
        setPointerDragging = false
        sawConsumedMove = false
        measureStartMillis = atMillis
    }

    /// Clear this node's gesture state and the dragging flag if this node set it. Leaves the
    /// tracker's after-lift window alone.
    fun clearOwnPointerState() {
        if (setPointerDragging) {
            tracker.pointerDragging = false
        }
        setPointerDragging = false
        sawConsumedMove = false
        keyboardVisibleAtGestureStart = false
        measureStartMillis = 0L
    }

    /// Whether the keyboard is showing (or opening) in this node's window. Read once per gesture.
    private fun isKeyboardVisible(): Boolean {
        val insets = ViewCompat.getRootWindowInsets(currentValueOf(LocalView)) ?: return false
        return insets.isVisible(WindowInsetsCompat.Type.ime())
    }
}
