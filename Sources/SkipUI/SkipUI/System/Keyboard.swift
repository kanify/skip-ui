// Copyright 2023–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if SKIP
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.State
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Density

/// Use to dismiss the keyboard on scroll.
///
/// Only a scroll that a finger is dragging dismisses the keyboard. Compose also dispatches
/// programmatic scrolls with `NestedScrollSource.Drag` (now `UserInput`): bringing a newly
/// focused text field into view when the keyboard opens, and keeping the focused field visible
/// when the keyboard insets shrink the viewport. Treating those as a drag hid the keyboard right
/// after it appeared whenever the field sat below the keyboard's top edge. `dragTracker` watches
/// the container's pointers and says whether a finger is actually dragging.
///
/// A fling after the finger lifts arrives as `NestedScrollSource.SideEffect` and never dismissed
/// the keyboard; that is unchanged.
///
/// - Seealso: `Modifier.scrollDismissesKeyboardMode(_:)`, `KeyboardDismissDragTracker`
struct KeyboardDismissingNestedScrollConnection: NestedScrollConnection {
    let keyboardController: State<SoftwareKeyboardController?>
    let focusManager: State<FocusManager?>
    let imeInsets: WindowInsets
    let density: Density
    let dragTracker: KeyboardDismissDragTracker

    override func onPreScroll(available: Offset, source: NestedScrollSource) -> Offset {
        if source == NestedScrollSource.Drag {
            let keyboardIsVisible = imeInsets.getBottom(density) > 0
            if keyboardIsVisible {
                if dragTracker.isDragging {
                    keyboardController.value?.hide()
                    focusManager.value?.clearFocus()
                } else {
                    dragTracker.noteIgnoredScroll()
                }
            }
        }
        return Offset.Zero
    }
}

#endif
