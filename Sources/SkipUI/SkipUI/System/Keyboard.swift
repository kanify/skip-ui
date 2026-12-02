// Copyright 2023–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if SKIP
extension ScrollDismissesKeyboardMode {
    /// Whether a finger drag on a scroll container dismisses the keyboard in this mode.
    ///
    /// - Seealso: `Modifier.dismissKeyboardOnScrollDrag(_:_:)` in `Skip/ScrollDragDismissesKeyboard.kt`
    var dismissesKeyboardOnScrollDrag: Bool {
        return self == .immediately || self == .interactively
    }
}
#endif
