// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp

/// The keyboard (IME) inset, read in the layout phase only.
///
/// A presentation root used to pad itself by the keyboard (`imePadding()`) and read the keyboard
/// inset while composing to build its safe area. Every frame of the keyboard's slide then changed
/// the root's size and the safe area, so every reader of the safe area (navigation stacks and their
/// bars, geometry readers, every `IgnoresSafeAreaLayout`) recomposed on every frame. Now:
///
/// - The safe area a root composes holds the bottom inset the window keeps with the keyboard down
///   (the navigation bar, or a display cutout): `restPx`. Composition never reads the keyboard.
/// - The root's content box is lifted above the keyboard by `keyboardLift`, a layout modifier: the
///   box is measured `reachPx` shorter, the part of the keyboard above that resting inset. Padding
///   `restPx` plus the lift is `max(rest, ime)`, the room the old padding left, so content sees the
///   same viewport, and a frame of the slide is a layout pass.
/// - `IgnoresSafeAreaLayout` expands into the bottom band less what the keyboard covers of it, and a
///   navigation stack pads its content by the same (`paddingBottomAboveKeyboard`), both in layout,
///   as the old composed values did.
/// - `ignoresSafeArea(.keyboard, edges: .bottom)` keeps a view where it is on screen while the
///   keyboard slides over it (`ignoresKeyboard`).
///
/// Read the values only in layout, draw or callback code; a read while composing would subscribe the
/// composition to every frame of the slide again.
@Stable
class KeyboardInsets internal constructor(private val ime: WindowInsets, private val rest: WindowInsets) {
    /// The keyboard's inset from the window's bottom, in px.
    fun imePx(density: Density): Int = ime.getBottom(density)

    /// The window's bottom inset with the keyboard down (navigation bar, display cutout), in px.
    fun restPx(density: Density): Int = rest.getBottom(density)

    /// How far the keyboard reaches above `restPx`, in px: 0 until its top passes the navigation bar's.
    fun reachPx(density: Density): Int = maxOf(0, imePx(density) - restPx(density))
}

/// The window's keyboard inset reader. The same instance while the window's insets objects are the
/// same, so a modifier built from it compares equal across recompositions.
@Composable
fun rememberKeyboardInsets(): KeyboardInsets {
    val ime = WindowInsets.ime
    val systemBars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    return remember(ime, systemBars, cutout) { KeyboardInsets(ime, systemBars.union(cutout)) }
}

/// The window's top inset, without the keyboard. Equal to `WindowInsets.safeDrawing`'s top (the
/// keyboard has no top inset), but a composition read of it does not subscribe to the keyboard:
/// `safeDrawing` includes the keyboard's insets object, which changes on every frame of its slide.
@Composable
fun systemBarsTopPx(): Int = WindowInsets.systemBars.union(WindowInsets.displayCutout).getTop(LocalDensity.current)

/// `systemBarsTopPx()` in dp.
@Composable
fun systemBarsTopDp(): Dp = with(LocalDensity.current) { systemBarsTopPx().toDp() }

/// The window's bottom inset with the keyboard down (navigation bar, display cutout). Safe to read
/// while composing: it does not change with the keyboard.
@Composable
fun keyboardRestBottomPx(): Int = WindowInsets.systemBars.union(WindowInsets.displayCutout).getBottom(LocalDensity.current)

/// `keyboardRestBottomPx()` in dp.
@Composable
fun keyboardRestBottomDp(): Dp = with(LocalDensity.current) { keyboardRestBottomPx().toDp() }

/// Lay the content out above the keyboard: measured `reachPx` shorter, placed at the top, reporting
/// the height it was given (so a centring parent does not move it). For a presentation root's content
/// box, inside the resting bottom inset.
fun Modifier.keyboardLift(keyboard: KeyboardInsets): Modifier = this then KeyboardLiftElement(keyboard)

/// Bottom padding of `bottom` less the keyboard's inset, in the layout phase. The navigation bar band
/// a container pads when it extends into it: the keyboard covers the band as it rises.
fun Modifier.paddingBottomAboveKeyboard(keyboard: KeyboardInsets, bottom: Dp): Modifier =
    this then BandElement(keyboard, bottom, isPadding = true)

/// A height of `height` less the keyboard's inset, in the layout phase: the underlay drawn in the band
/// `paddingBottomAboveKeyboard` leaves.
fun Modifier.heightAboveKeyboard(keyboard: KeyboardInsets, height: Dp): Modifier =
    this then BandElement(keyboard, height, isPadding = false)

/// `ignoresSafeArea(.keyboard, edges: .bottom)`: the view keeps its place on screen and the keyboard
/// slides over it. It is measured with the keyboard's reach added below (so a view that fills keeps
/// its full height), reports only the part above the keyboard, and is placed at its top, so its top
/// edge stays put. Once the keyboard covers it entirely it is not placed (no drawing, input or
/// accessibility) until the keyboard goes down. The reach is the root's lift, which is exact for a
/// view whose bottom is the content's bottom edge; a view laid out higher (above app chrome) moves
/// down by that chrome's height as the keyboard rises, and is covered once the keyboard is up.
fun Modifier.ignoresKeyboard(keyboard: KeyboardInsets): Modifier = this then IgnoresKeyboardElement(keyboard)

private data class KeyboardLiftElement(val keyboard: KeyboardInsets) : ModifierNodeElement<KeyboardLiftNode>() {
    override fun create(): KeyboardLiftNode = KeyboardLiftNode(keyboard)
    override fun update(node: KeyboardLiftNode) {
        node.keyboard = keyboard
    }
}

private class KeyboardLiftNode(var keyboard: KeyboardInsets) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val lift = if (constraints.hasBoundedHeight) keyboard.reachPx(this).coerceIn(0, constraints.maxHeight) else 0
        if (lift == 0) {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val height = constraints.maxHeight - lift
        val placeable = measurable.measure(constraints.copy(minHeight = minOf(constraints.minHeight, height), maxHeight = height))
        val reported = (placeable.height + lift).coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(placeable.width, reported) { placeable.place(0, 0) }
    }
}

private data class BandElement(val keyboard: KeyboardInsets, val size: Dp, val isPadding: Boolean) : ModifierNodeElement<BandNode>() {
    override fun create(): BandNode = BandNode(keyboard, size, isPadding)
    override fun update(node: BandNode) {
        node.keyboard = keyboard
        node.size = size
        node.isPadding = isPadding
    }
}

private class BandNode(var keyboard: KeyboardInsets, var size: Dp, var isPadding: Boolean) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val band = maxOf(0, size.roundToPx() - keyboard.imePx(this))
        if (isPadding) {
            val inner = if (constraints.hasBoundedHeight) {
                val max = maxOf(0, constraints.maxHeight - band)
                constraints.copy(minHeight = minOf(constraints.minHeight, max), maxHeight = max)
            } else {
                constraints
            }
            val placeable = measurable.measure(inner)
            val height = (placeable.height + band).coerceIn(constraints.minHeight, constraints.maxHeight)
            return layout(placeable.width, height) { placeable.place(0, 0) }
        }
        val height = band.coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        return layout(placeable.width, height) { placeable.place(0, 0) }
    }
}

private data class IgnoresKeyboardElement(val keyboard: KeyboardInsets) : ModifierNodeElement<IgnoresKeyboardNode>() {
    override fun create(): IgnoresKeyboardNode = IgnoresKeyboardNode(keyboard)
    override fun update(node: IgnoresKeyboardNode) {
        node.keyboard = keyboard
    }
}

private class IgnoresKeyboardNode(var keyboard: KeyboardInsets) : Modifier.Node(), LayoutModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val reach = keyboard.reachPx(this)
        if (reach <= 0) {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val extended = if (constraints.hasBoundedHeight) {
            val max = constraints.maxHeight + reach
            val min = if (constraints.minHeight == constraints.maxHeight) max else constraints.minHeight
            constraints.copy(minHeight = min, maxHeight = max)
        } else {
            constraints
        }
        val placeable = measurable.measure(extended)
        val shown = placeable.height - reach
        if (shown <= 0) {
            return layout(placeable.width, constraints.minHeight) {}
        }
        return layout(placeable.width, shown.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            placeable.place(0, 0)
        }
    }
}
