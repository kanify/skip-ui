// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/// Dismiss the keyboard when a finger starts dragging a scroll container, for
/// `scrollDismissesKeyboard(.immediately)` and `.interactively` (one path for both).
///
/// `interactionSource` is the container's own scroll state interaction source (`ScrollState`,
/// `LazyListState` or `LazyGridState`). The container's scrollable emits `DragInteraction.Start` on
/// it when it takes a finger drag: after the drag crosses its touch slop, including a flick that
/// crosses the slop and lifts within one frame, and on the touch that stops a running fling. When
/// that happens with the keyboard visible, the keyboard is hidden and focus cleared.
///
/// Scrolls that are not a finger drag of this container emit no drag interaction and never
/// dismiss: the scroll that brings a newly focused text field into view, the scroll that keeps it
/// in view when the keyboard insets resize the viewport, `scrollTo` and `scrollToItem`, and mouse
/// wheel, trackpad and key scrolling. Neither does the drag of a nested scroller that is not one of
/// these containers (a pager page swipe, a text editor's inner scroll). A child that consumes a
/// drag (a text selection drag, a slider, a swipe action) keeps it from this container; if the child
/// stops consuming while the finger is still down, the container may take the drag over and scroll
/// under the finger, and then it dismisses like any other drag of the page.
///
/// Call it from the container's composition with `dismisses` true only for a dismissing mode; with
/// `dismisses` false it does nothing.
@Composable
fun DismissKeyboardOnScrollDrag(interactionSource: InteractionSource, dismisses: Boolean) {
    if (!dismisses) {
        return
    }
    // Updated each composition and read when a drag starts, so the collector never acts on a
    // controller, focus manager or density from an earlier composition. The insets object reads its
    // current value on every getBottom call.
    val keyboardController = rememberUpdatedState(LocalSoftwareKeyboardController.current)
    val focusManager = rememberUpdatedState(LocalFocusManager.current)
    val density = rememberUpdatedState(LocalDensity.current)
    val imeInsets = rememberUpdatedState(WindowInsets.ime)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && imeInsets.value.getBottom(density.value) > 0) {
                keyboardController.value?.hide()
                focusManager.value?.clearFocus()
                android.util.Log.i("SkipUI", "scrollDismissesKeyboard: a finger drag on the scroll container dismissed the keyboard")
            }
        }
    }
}
