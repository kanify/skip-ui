// Copyright 2026 Skip
// SPDX-License-Identifier: MPL-2.0
package skip.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.modifier.ModifierLocalModifierNode
import androidx.compose.ui.modifier.modifierLocalMapOf
import androidx.compose.ui.modifier.modifierLocalOf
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
class KeyboardInsets internal constructor(private val ime: WindowInsets, private val rest: WindowInsets, internal val density: Density) {
    /// The bottom of the insets an ancestor already consumed where `keyboardLift` sits, in px, as
    /// `onConsumedWindowInsetsChanged` reports them. Material3's `ModalBottomSheet` pads its content by the keyboard
    /// itself (`imePadding()`) and so consumes it: inside every sheet and cover the keyboard is already applied above
    /// the presentation root.
    ///
    /// Only the bottom is kept. The same sheet also consumes a top inset equal to its slide offset (material3 1.4.0
    /// `ModalBottomSheetContent`), so the consumed insets are a new value on every frame of a slide or drag. Holding
    /// the whole insets object wrote this state, and remeasured the root's content box, on every one of those frames;
    /// an equal Int writes nothing.
    internal val consumedBottomPx: MutableIntState = mutableIntStateOf(0)

    /// The consumed insets object itself, read live in the measure block. Its values are snapshot state (the
    /// keyboard's insets object is one of them), so a read there follows every frame of the keyboard's slide.
    /// `consumedBottomPx` alone is a snapshot taken when the consumed SET changes, which does not happen when the
    /// keyboard moves: inside every sheet it stayed 0 as the keyboard rose, so the content box was lifted a second
    /// time on top of Material3's own padding and the sheet's content lost its height (1.59.4-shvr.32). Not snapshot
    /// state: `consumedBottomPx` still invalidates the measure when the set changes, and equal writes stay silent.
    internal var consumedInsets: WindowInsets = WindowInsets(0, 0, 0, 0)

    /// The keyboard's inset from the window's bottom, in px.
    fun imePx(density: Density): Int = ime.getBottom(density)

    /// The window's bottom inset with the keyboard down (navigation bar, display cutout), in px.
    fun restPx(density: Density): Int = rest.getBottom(density)

    /// How far the keyboard reaches above `restPx`, in px: 0 until its top passes the navigation bar's.
    fun reachPx(density: Density): Int = maxOf(0, imePx(density) - restPx(density))

    /// What the root still has to do about the keyboard, in px, beyond the resting inset its safe area pads: the
    /// room needed from the window's bottom is `max(rest, ime)`; an ancestor may already have padded `consumedBottomPx` of it
    /// and the safe area pads `rest`. Positive: lift the content by that much. Negative (inside a Material3 sheet,
    /// which already padded the whole keyboard): the resting inset is under the keyboard, so give it back to the
    /// content. In the activity's window nothing is consumed and this is `reachPx`.
    fun liftPx(density: Density): Int {
        val ime = imePx(density)
        val rest = restPx(density)
        // Read the Int so a change of the consumed set remeasures; take the value live from the set itself.
        consumedBottomPx.intValue
        val already = consumedInsets.getBottom(density)
        return maxOf(rest, ime) - already - rest
    }
}

/// The window's keyboard inset reader. The same instance while the window's insets objects are the
/// same, so a modifier built from it compares equal across recompositions.
@Composable
fun rememberKeyboardInsets(): KeyboardInsets {
    val ime = WindowInsets.ime
    val systemBars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    val density = LocalDensity.current
    return remember(ime, systemBars, cutout, density) { KeyboardInsets(ime, systemBars.union(cutout), density) }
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

/// Lay the content out above the keyboard: measured `liftPx` shorter (or, where an ancestor already padded the
/// keyboard, as much taller as the resting inset the keyboard now covers), placed at the top, reporting the height it
/// was given (so a centring parent does not move it). For a presentation root's content box, inside the resting
/// bottom inset. Reads the insets its ancestors consumed, as `imePadding()` did: a raw read of the keyboard inside a
/// Material3 sheet, which pads the keyboard itself, lifted the content a second time and squeezed it to nothing.
fun Modifier.keyboardLift(keyboard: KeyboardInsets): Modifier =
    this.onConsumedWindowInsetsChanged {
        // The object first, so the measure this write triggers reads the new set.
        keyboard.consumedInsets = it
        keyboard.consumedBottomPx.intValue = it.getBottom(keyboard.density)
    } then KeyboardLiftElement(keyboard)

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
        val lift = if (constraints.hasBoundedHeight) {
            keyboard.liftPx(this).coerceIn(-keyboard.restPx(this), constraints.maxHeight)
        } else {
            0
        }
        if (lift == 0) {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        // Positive: shorter by the lift. Negative: taller by the resting inset the keyboard covers, running into
        // the safe-area padding below (placed at the top, so it extends downward only).
        val height = maxOf(0, constraints.maxHeight - lift)
        val tight = constraints.minHeight == constraints.maxHeight
        val inner = constraints.copy(minHeight = if (tight) height else minOf(constraints.minHeight, height), maxHeight = height)
        val placeable = measurable.measure(inner)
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

/// Set below a view that already ignores the keyboard, so a nested one does not extend a second time: the outer view
/// is laid out at its resting size already, and the inner view sits where it would with the keyboard down.
private val ModifierLocalIgnoresKeyboard = modifierLocalOf { false }

private class IgnoresKeyboardNode(var keyboard: KeyboardInsets) : Modifier.Node(), LayoutModifierNode, ModifierLocalModifierNode {
    override val providedValues = modifierLocalMapOf(ModifierLocalIgnoresKeyboard to true)

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val reach = if (ModifierLocalIgnoresKeyboard.current) 0 else keyboard.reachPx(this)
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
