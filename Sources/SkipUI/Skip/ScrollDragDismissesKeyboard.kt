// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity

/// Dismiss the keyboard when a finger drag that this scroll container takes moves its content, for
/// `scrollDismissesKeyboard(.immediately)` and `.interactively` (one path for both).
///
/// Put the returned modifier on the scrolling node itself, before the scrollable in the chain, so
/// its nested scroll connection receives that scrollable's pre-scroll. `interactionSource` is the
/// container's own scroll state interaction source (`ScrollState`, `LazyListState` or
/// `LazyGridState`).
///
/// The rule, in two steps:
/// - The container's scrollable emits `DragInteraction.Start` on that source when it takes a finger
///   drag (past its touch slop), and also on a touch that lands while it is already scrolling (a
///   fling, a bring-into-view or a `scrollTo` animation), with no movement. Start arms; the matching
///   `Stop` or `Cancel`, or the drag's pre-fling, disarms.
/// - While armed, the first non-zero `UserInput` pre-scroll dismisses the keyboard if it is
///   visible, then disarms until the next drag.
///
/// So a touch that only stops an animation (a second tap while a focused field is being scrolled
/// into view) arms and disarms without a non-zero delta and never dismisses. Scrolls that are not
/// this container's drag never arm it: bringing a focused field into view, keeping it in view when
/// the keyboard resizes the viewport, `scrollTo`, mouse wheel and key scrolling. While a finger drag
/// holds the scroll, a lower-priority bring-into-view cannot scroll at all. A nested scroller's drag
/// reaches this connection too, but this container's own state did not start a drag, so it is not
/// armed; a nested SkipUI scroll container dismisses through its own connection.
///
/// The interactions are collected in a separate coroutine, so a flick that crosses the slop and
/// lifts within one frame can pass its deltas through before Start is seen; such a flick does not
/// dismiss (a drag that lasts a further frame does). If a child that took the drag (a text selection
/// drag, a slider) stops taking it while the finger is down, Compose can hand the drag to this
/// container, which then scrolls under the finger and dismisses like any drag of the page.
///
/// With `dismisses` false this returns the modifier unchanged and collects nothing.
@Composable
fun Modifier.dismissKeyboardOnScrollDrag(interactionSource: InteractionSource, dismisses: Boolean): Modifier {
    if (!dismisses) {
        return this
    }
    val dismisser = remember { ScrollDragKeyboardDismisser() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    // Plain fields refreshed after every composition and read when a drag delta arrives, so the
    // connection never acts on a controller, focus manager or density from an earlier composition.
    // The insets object reads its current value on every getBottom call.
    SideEffect {
        dismisser.keyboardController = keyboardController
        dismisser.focusManager = focusManager
        dismisser.density = density
        dismisser.imeInsets = imeInsets
    }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> dismisser.armed = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> dismisser.armed = false
            }
        }
    }
    return this.nestedScroll(dismisser.connection)
}

private class ScrollDragKeyboardDismisser {
    var armed = false
    var keyboardController: SoftwareKeyboardController? = null
    var focusManager: FocusManager? = null
    var density: Density? = null
    var imeInsets: WindowInsets? = null

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (armed && source == NestedScrollSource.UserInput && available != Offset.Zero) {
                dismissIfKeyboardVisible()
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            // Runs after the last delta of a drag: the drag is over.
            armed = false
            return Velocity.Zero
        }
    }

    private fun dismissIfKeyboardVisible() {
        val density = density ?: return
        val imeInsets = imeInsets ?: return
        if (imeInsets.getBottom(density) > 0) {
            armed = false
            keyboardController?.hide()
            focusManager?.clearFocus()
            android.util.Log.d("SkipUI", "scrollDismissesKeyboard: a finger drag on the scroll container dismissed the keyboard")
        }
    }
}
