// Copyright 2023–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if SKIP
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity

/// The drag tracker for a scroll container whose keyboard dismissal mode is `mode`, or nil when
/// the mode does not dismiss the keyboard on scroll (then neither the tracker node nor the
/// connection is installed, as before).
@Composable func rememberKeyboardDismissDragTracker(_ mode: ScrollDismissesKeyboardMode) -> KeyboardDismissDragTracker? {
    let tracker = remember { KeyboardDismissDragTracker() }
    return mode == .immediately || mode == .interactively ? tracker : nil
}

/// The keyboard drag tracker of the nearest enclosing ScrollView, for a lazy stack or grid that
/// scrolls in its place. Nil when that ScrollView does not dismiss the keyboard on scroll.
let LocalKeyboardDismissDragTracker: ProvidableCompositionLocal<KeyboardDismissDragTracker?> = compositionLocalOf { nil as KeyboardDismissDragTracker? }

/// Use to dismiss the keyboard on scroll.
///
/// Only a scroll that a finger is dragging dismisses the keyboard. Compose also dispatches
/// programmatic scrolls with `NestedScrollSource.Drag` (now `UserInput`): bringing a newly
/// focused text field into view when the keyboard opens, and keeping the focused field visible
/// when the keyboard insets shrink the viewport. Treating those as a drag hid the keyboard right
/// after it appeared whenever the field sat below the keyboard's top edge. `dragTracker`, fed by
/// a pointer node on the scrolling node, says whether a finger is dragging, including the queued
/// deltas of a drag whose finger has already lifted (see `KeyboardDismissDragTracker`).
///
/// A fling after the finger lifts arrives as `NestedScrollSource.SideEffect` and never dismissed
/// the keyboard; that is unchanged. A mouse wheel, trackpad or keyboard scroll has no pressed
/// pointer (`Wheel` and `Drag` share `UserInput`'s value in Compose 1.11), so it no longer
/// dismisses the keyboard.
///
/// - Seealso: `Modifier.scrollDismissesKeyboardMode(_:dragTracker:)`, `KeyboardDismissDragTracker`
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

    // The scrollable runs `onPreFling` after the last delta of a drag, also for a cancelled drag,
    // so the drag's scroll has ended here.
    override func onPreFling(available: Velocity) async -> Velocity {
        dragTracker.scrollEnded()
        return Velocity.Zero
    }
}

#endif
