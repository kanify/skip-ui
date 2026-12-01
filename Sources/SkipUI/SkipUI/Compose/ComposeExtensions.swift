// Copyright 2023–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if SKIP
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

extension Modifier {
    /// Fill available width similar to `.frame(maxWidth: .infinity)`.
    ///
    /// - Seealso: `flexibleWidth(ideal:min:max:)`
    @Composable public func fillWidth() -> Modifier {
        return flexibleWidth(max: Float.flexibleFill)
    }

    /// Fill available height similar to `.frame(maxHeight: .infinity)`.
    ///
    /// - Seealso: `flexibleHeight(ideal:min:max:)`
    @Composable public func fillHeight() -> Modifier {
        return flexibleHeight(max: Float.flexibleFill)
    }

    /// Fill available size similar to `.frame(maxWidth: .infinity, maxHeight: .infinity)`.
    ///
    /// - Seealso: `flexibleWidth(ideal:min:max:)`
    /// - Seealso: `flexibleHeight(ideal:min:max:)`
    @Composable public func fillSize() -> Modifier {
        return fillWidth().fillHeight()
    }

    /// SwiftUI-like flexible layout.
    ///
    /// - Seealso: `.frame(minWidth:idealWidth:maxWidth:)`
    /// - Warning: Containers with child content should use the `ComposeContainer` composable instead.
    @Composable public func flexibleWidth(ideal: Float? = nil, min: Float? = nil, max: Float? = nil) -> Modifier {
        if let flexible = EnvironmentValues.shared._flexibleWidth {
            return then(flexible(ideal, min, max))
        } else {
            let modifier = max == Float.flexibleFill ? fillMaxWidth() : self
            return modifier.applyNonExpandingFlexibleWidth(ideal: ideal, min: min, max: max)
        }
    }

    /// SwiftUI-like flexible layout.
    ///
    ///
    /// - Seealso: `.frame(minHeight:idealHeight:maxHeight:)`
    /// - Warning: Containers with child content should use the `ComposeContainer` composable instead.
    @Composable public func flexibleHeight(ideal: Float? = nil, min: Float? = nil, max: Float? = nil) -> Modifier {
        if let flexible = EnvironmentValues.shared._flexibleHeight {
            return then(flexible(ideal, min, max))
        } else {
            let modifier = max == Float.flexibleFill ? fillMaxHeight() : self
            return modifier.applyNonExpandingFlexibleHeight(ideal: ideal, min: min, max: max)
        }
    }

    /// For internal use.
    func applyNonExpandingFlexibleWidth(ideal: Float? = nil, min: Float? = nil, max: Float? = nil) -> Modifier {
        if let min, min! > Float(0), let max, max! >= Float(0) {
            return requiredWidthIn(min: min!.dp, max: max!.dp)
        } else if let min, min! > Float(0) {
            return requiredWidthIn(min: min!.dp)
        } else if let max, max! >= Float(0) {
            return requiredWidthIn(max: max!.dp)
        } else {
            return self
        }
    }

    /// For internal use.
    func applyNonExpandingFlexibleHeight(ideal: Float? = nil, min: Float? = nil, max: Float? = nil) -> Modifier {
        if let min, min! > Float(0), let max, max! >= Float(0) {
            return requiredHeightIn(min: min!.dp, max: max!.dp)
        } else if let min, min! > Float(0) {
            return requiredHeightIn(min: min!.dp)
        } else if let max, max! >= Float(0) {
            return requiredHeightIn(max: max!.dp)
        } else {
            return self
        }
    }

    /// For internal use.
    func ignoreHorizontalContentPadding(start leadingPadding: Dp, end trailingPadding: Dp) -> Modifier {
        self.layout { measurable, constraints in
            let overriddenWidth = constraints.maxWidth + leadingPadding.roundToPx() + trailingPadding.roundToPx()
            let placeable = measurable.measure(constraints.copy(maxWidth: overriddenWidth))
            return layout(width: placeable.width, height: placeable.height) {
                placeable.place(x: 0, y: 0)
            }
        }
    }

    /// Add padding equivalent to the given safe area.
    @Composable func padding(safeArea: SafeArea) -> Modifier {
        let density = LocalDensity.current
        let layoutDirection = LocalLayoutDirection.current
        let top = with(density) { (safeArea.safeBoundsPx.top - safeArea.presentationBoundsPx.top).toDp() }
        let left = with(density) { (safeArea.safeBoundsPx.left - safeArea.presentationBoundsPx.left).toDp() }
        let bottom = with(density) { (safeArea.presentationBoundsPx.bottom - safeArea.safeBoundsPx.bottom).toDp() }
        let right = with(density) { (safeArea.presentationBoundsPx.right - safeArea.safeBoundsPx.right).toDp() }
        let start = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl ? right : left
        let end = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl ? left : right
        return self.padding(top: top, start: start, bottom: bottom, end: end)
    }

    /// Invoke the given closure with the modified view's root bounds.
    ///
    /// Inside a sliding or dragged sheet, the bounds are reported at the sheet's settled position.
    /// See `LocalPresentationTranslation`.
    @Composable func onGloballyPositionedInRoot(perform: (Rect) -> Void) -> Modifier {
        let translation = LocalPresentationTranslation.current
        return self.onGloballyPositioned {
            let bounds = settledBoundsInRoot(of: $0, translation: translation)
            if bounds != Rect.Zero {
                perform(bounds)
            }
        }
    }

    /// Invoke the given closure with the modified view's root bounds, exactly as `onGloballyPositionedInRoot`
    /// reports them, and with the view's own layout size in px.
    ///
    /// The bounds are clipped by every clipping ancestor, such as a scroll view, but the size is not: it is the
    /// size the view was laid out at, which is what SwiftUI's `GeometryProxy.size` reports.
    @Composable func onGloballyPositionedInRootWithSize(perform: (Rect, IntSize) -> Void) -> Modifier {
        let translation = LocalPresentationTranslation.current
        return self.onGloballyPositioned {
            let bounds = settledBoundsInRoot(of: $0, translation: translation)
            if bounds != Rect.Zero {
                perform(bounds, $0.size)
            }
        }
    }

    /// Invoke the given closure with the modified view's window bounds.
    ///
    /// Inside a sliding or dragged sheet, the bounds are reported at the sheet's settled position.
    /// See `LocalPresentationTranslation`.
    @Composable func onGloballyPositionedInWindow(perform: (Rect) -> Void) -> Modifier {
        let translation = LocalPresentationTranslation.current
        return self.onGloballyPositioned {
            let translationPx = translation?.currentPx() ?? Float(0.0)
            let bounds = translationPx == Float(0.0) ? $0.boundsInWindow() : settledBoundsInWindow(of: $0, translationPx: translationPx)
            if bounds != Rect.Zero {
                perform(bounds)
            }
        }
    }

    /// Install the keyboard-dismissing nested scroll connection for `mode` on a scroll container.
    ///
    /// `dragTracker` must also be installed with `keyboardDismissDragTracking(_:)` on the scrolling
    /// node inside the container, before its scrollable, so the connection can tell a finger drag
    /// from a programmatic scroll. Get it from `rememberKeyboardDismissDragTracker(_:)`.
    @Composable func scrollDismissesKeyboardMode(_ mode: ScrollDismissesKeyboardMode, dragTracker: KeyboardDismissDragTracker?) -> Modifier {
        guard let dragTracker = dragTracker, mode == .immediately || mode == .interactively else {
            return self
        }
        let keyboardController = rememberUpdatedState(LocalSoftwareKeyboardController.current)
        let focusManager = rememberUpdatedState(LocalFocusManager.current)
        let imeInsets = WindowInsets.ime
        let density = LocalDensity.current
        let nestedScrollConnection = remember(dragTracker) {
            KeyboardDismissingNestedScrollConnection(keyboardController: keyboardController, focusManager: focusManager, imeInsets: imeInsets, density: density, dragTracker: dragTracker)
        }
        return self.nestedScroll(nestedScrollConnection)
    }
}

/// Supplies how far, in px, the presentation that contains a view is currently placed below its settled
/// position, for example while a sheet slides open or closed or is dragged.
///
/// Material3 moves a sheet by its layout placement, so without this every position-keyed state inside the
/// sheet (the presentation bounds, bar positions, geometry readers) changed and recomposed on every frame of
/// the slide. `onGloballyPositionedInRoot` and `onGloballyPositionedInWindow` subtract this translation, so
/// they report the same settled bounds for the whole slide and equal values write no state. `currentPx` is
/// read only inside the positioned callbacks, never during composition.
final class PresentationTranslation {
    let currentPx: () -> Float

    init(currentPx: @escaping () -> Float) {
        self.currentPx = currentPx
    }
}

/// The translation of the enclosing sheet, or nil outside a sheet.
let LocalPresentationTranslation: ProvidableCompositionLocal<PresentationTranslation?> = compositionLocalOf { nil as PresentationTranslation? }

/// Compose content that opens its own window, such as a dialog, a popup menu or a confirmation sheet, without the
/// enclosing sheet's translation.
///
/// Compose passes composition locals into dialog and popup windows. Those windows do not move with the sheet, so
/// subtracting its offset would misplace their positions, and nothing would correct them once the sheet settles.
@Composable func WithoutPresentationTranslation(content: @Composable () -> Void) {
    // SKIP INSERT: val providedNoTranslation = LocalPresentationTranslation provides null
    CompositionLocalProvider(providedNoTranslation) {
        content()
    }
}

/// The root bounds of the given layout at its presentation's settled position. See `LocalPresentationTranslation`.
private func settledBoundsInRoot(of coordinates: LayoutCoordinates, translation: PresentationTranslation?) -> Rect {
    let bounds = coordinates.boundsInRoot()
    guard let translation, bounds != Rect.Zero else {
        return bounds
    }
    let translationPx = translation.currentPx()
    guard translationPx != Float(0.0) else {
        return bounds
    }
    return Rect(left: bounds.left, top: bounds.top - translationPx, right: bounds.right, bottom: bounds.bottom - translationPx)
}

/// The window bounds the given layout would have if its presentation were moved up by `translationPx`.
///
/// Matches `boundsInWindow()`: the translation is removed from the root bounds *before* they are clamped to
/// the root, because a sheet that is still sliding in extends past the bottom of its window.
private func settledBoundsInWindow(of coordinates: LayoutCoordinates, translationPx: Float) -> Rect {
    let root = coordinates.findRootCoordinates()
    let rootWidth = Float(root.size.width)
    let rootHeight = Float(root.size.height)
    let bounds = coordinates.boundsInRoot()
    let left = max(Float(0.0), min(bounds.left, rootWidth))
    let top = max(Float(0.0), min(bounds.top - translationPx, rootHeight))
    let right = max(Float(0.0), min(bounds.right, rootWidth))
    let bottom = max(Float(0.0), min(bounds.bottom - translationPx, rootHeight))
    if left == right || top == bottom {
        return Rect.Zero
    }
    let topLeft = root.localToWindow(Offset(x: left, y: top))
    let bottomRight = root.localToWindow(Offset(x: right, y: bottom))
    return Rect(left: topLeft.x, top: topLeft.y, right: bottomRight.x, bottom: bottomRight.y)
}

extension PaddingValues {
    /// Convert padding values to edge insets in `dp` units.
    @Composable public func asEdgeInsets() -> EdgeInsets {
        let layoutDirection = EnvironmentValues.shared.layoutDirection == .rightToLeft ?     androidx.compose.ui.unit.LayoutDirection.Rtl : androidx.compose.ui.unit.LayoutDirection.Ltr
        let top = Double(calculateTopPadding().value)
        let left = Double(calculateLeftPadding(layoutDirection).value)
        let bottom = Double(calculateBottomPadding().value)
        let right = Double(calculateRightPadding(layoutDirection).value)
        return EdgeInsets(top: top, leading: left, bottom: bottom, trailing: right)
    }

    /// Add two PaddingValues together, returning a new PaddingValues with combined insets.
    @Composable public func adding(_ other: PaddingValues) -> PaddingValues {
        let insets1 = self.asEdgeInsets()
        let insets2 = other.asEdgeInsets()
        return PaddingValues(
            start: (insets1.leading + insets2.leading).dp,
            top: (insets1.top + insets2.top).dp,
            end: (insets1.trailing + insets2.trailing).dp,
            bottom: (insets1.bottom + insets2.bottom).dp
        )
    }
}

#endif
