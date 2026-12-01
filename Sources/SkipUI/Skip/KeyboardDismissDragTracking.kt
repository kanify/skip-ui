// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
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
import kotlin.math.abs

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
/// Only a gesture that began with the keyboard already visible can report a drag: the node reads
/// the keyboard's visibility once, when the gesture's first pointer goes down. A gesture that began
/// with the keyboard down (a long press that focuses a field before it lifts, then wobbles or
/// drags a selection) never dismisses the keyboard it opened.
///
/// `isDragging` is true in two cases:
/// - A touch or stylus pointer is down on the scrolling node and, since the last pointer went
///   down, has moved half the touch slop. This only says a finger may be dragging: a sloppy tap
///   can move that far, but it clears again when the tap lifts (the scrollable did not take it),
///   and a text field takes focus, and so opens the keyboard, only when the tap lifts. A pointer
///   going down restarts the measurement, so a finger resting after a drag does not count while
///   another finger taps a field.
/// - The last pointer lifted after a drag that the scrollable took (a descendant consumed a move
///   of a pressed pointer), and the scroll that drag started has not ended yet. The scrollable
///   queues its drag deltas and runs them in a coroutine after the pointer event, so the deltas
///   of a quick flick can reach the connection after the lift. This lasts until the connection's
///   `onPreFling` (which runs after the last drag delta, also for a cancelled drag), a new pointer
///   going down, or `scrollEndGraceMillis` after the lift, whichever comes first.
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

    internal fun reset() {
        pointerDragging = false
        scrollEndDeadlineMillis = 0L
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
            node.resetGesture()
            node.tracker.reset()
            node.tracker = tracker
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "keyboardDismissDragTracking"
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class KeyboardDismissDragTrackingNode(var tracker: KeyboardDismissDragTracker) : Modifier.Node(), PointerInputModifierNode, CompositionLocalConsumerModifierNode {
    /// Where each pressed pointer was when the measurement last restarted.
    private val startPositions = HashMap<PointerId, Offset>()
    /// A descendant consumed a move of a pressed pointer during this gesture: the scrollable (or
    /// another draggable) took the drag.
    private var sawConsumedMove = false
    /// The keyboard was visible when this gesture's first pointer went down. Read once per gesture
    /// and kept until every pointer is up, also across a second pointer going down.
    private var keyboardVisibleAtGestureStart = false
    /// This node set the shared tracker's `pointerDragging` during this gesture.
    private var setPointerDragging = false

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val changes = pointerEvent.changes
        if (pass == PointerEventPass.Initial) {
            // Initial pass: before any descendant, the scrollable included, sees the event, so the
            // flag is set before the scroll the move leads to.
            if (changes.any { it.pressed && !it.previousPressed }) {
                // A pointer went down. Start measuring again from where every pressed pointer is
                // now, so a finger left resting after a drag does not count as dragging while
                // another finger taps a field.
                if (changes.none { it.previousPressed }) {
                    keyboardVisibleAtGestureStart = isKeyboardVisible()
                }
                startPositions.clear()
                for (change in changes) {
                    if (change.pressed) {
                        startPositions[change.id] = change.position
                    }
                }
                sawConsumedMove = false
                setPointerDragging = false
                tracker.reset()
                return
            }
            if (keyboardVisibleAtGestureStart && !tracker.pointerDragging) {
                val threshold = currentValueOf(LocalViewConfiguration).touchSlop / 2f
                for (change in changes) {
                    if (!change.pressed || change.type == PointerType.Mouse) {
                        continue
                    }
                    val start = startPositions[change.id]
                    if (start == null) {
                        startPositions[change.id] = change.position
                    } else if (abs(change.position.x - start.x) >= threshold || abs(change.position.y - start.y) >= threshold) {
                        tracker.pointerDragging = true
                        setPointerDragging = true
                        break
                    }
                }
            }
        } else if (pass == PointerEventPass.Final) {
            // Final pass: after the scrollable has handled the event on the Main pass.
            for (change in changes) {
                if (change.pressed && change.isConsumed && change.positionChangeIgnoreConsumed() != Offset.Zero) {
                    sawConsumedMove = true
                }
            }
            if (changes.none { it.pressed }) {
                // The last pointer lifted. A drag the scrollable took may still have deltas queued:
                // keep accepting them until its scroll ends. A tap (or any touch the scrollable did
                // not take) ends here.
                val wasScrollDrag = tracker.pointerDragging && sawConsumedMove
                resetGesture()
                tracker.pointerDragging = false
                if (wasScrollDrag) {
                    tracker.awaitScrollEnd()
                }
            }
        }
    }

    override fun onCancelPointerInput() {
        // The scrollable is cancelled with us and still stops its drag (and runs its queued
        // deltas), so a cancelled scroll drag waits for its scroll to end like a lift does.
        // Otherwise clear only what this node set: another node sharing the tracker may have
        // opened the after-lift window, and a later cancel here must not wipe it.
        val wasScrollDrag = tracker.pointerDragging && sawConsumedMove
        clearOwnPointerState()
        if (wasScrollDrag) {
            tracker.awaitScrollEnd()
        }
    }

    override fun onDetach() {
        clearOwnPointerState()
    }

    private fun clearOwnPointerState() {
        if (setPointerDragging) {
            tracker.pointerDragging = false
        }
        resetGesture()
    }

    /// Whether the keyboard is showing (or opening) in this node's window. Read once per gesture.
    private fun isKeyboardVisible(): Boolean {
        val insets = ViewCompat.getRootWindowInsets(currentValueOf(LocalView)) ?: return false
        return insets.isVisible(WindowInsetsCompat.Type.ime())
    }

    // Not shared with siblings: this node sits on the scrolling node, whose scrollable already
    // hit-tests the same area without sharing, so hit testing is exactly what it was.
    override fun sharePointerInputWithSiblings(): Boolean {
        return false
    }

    fun resetGesture() {
        startPositions.clear()
        sawConsumedMove = false
        keyboardVisibleAtGestureStart = false
        setPointerDragging = false
    }
}
