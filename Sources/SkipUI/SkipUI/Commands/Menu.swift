// Copyright 2023–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if !SKIP_BRIDGE
import Foundation
#if SKIP
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
#endif

// Use a class to avoid copying so that we can update our toggleMenu action on the current instance
// SKIP @bridge
public final class Menu : View, Renderable {
    let content: ComposeBuilder
    let label: ComposeBuilder
    let primaryAction: (() -> Void)?
    var toggleMenu: () -> Void = {}

    public init(@ViewBuilder content: () -> any View, @ViewBuilder label: () -> any View) {
        self.content = ComposeBuilder.from(content)
        #if SKIP
        self.label = ComposeBuilder(view: Button(action: { self.toggleMenu() }, label: label))
        #else
        self.label = ComposeBuilder(view: EmptyView())
        #endif
        self.primaryAction = nil
    }

    public convenience init(_ titleKey: LocalizedStringKey, @ViewBuilder content: () -> any View) {
        self.init(content: content, label: { Text(titleKey) })
    }

    public convenience init(_ titleResource: LocalizedStringResource, @ViewBuilder content: () -> any View) {
        self.init(content: content, label: { Text(titleResource) })
    }

    public convenience init(_ title: String, @ViewBuilder content: () -> any View) {
        self.init(content: content, label: { Text(verbatim: title) })
    }

    public init(@ViewBuilder content: () -> any View, @ViewBuilder label: () -> any View, primaryAction: @escaping () -> Void) {
        self.content = ComposeBuilder.from(content)
        // We don't use a Button because we can't attach a long press detector to it
        // So currently, any Menu with a primaryAction ignores .buttonStyle
        self.label = ComposeBuilder.from(label)
        self.primaryAction = primaryAction
    }

    public convenience init(_ titleKey: LocalizedStringKey, @ViewBuilder content: () -> any View, primaryAction: @escaping () -> Void) {
        self.init(content: content, label: { Text(titleKey) }, primaryAction: primaryAction)
    }

    public convenience init(_ titleResource: LocalizedStringResource, @ViewBuilder content: () -> any View, primaryAction: @escaping () -> Void) {
        self.init(content: content, label: { Text(titleResource) }, primaryAction: primaryAction)
    }

    public convenience init(_ title: String, @ViewBuilder content: () -> any View, primaryAction: @escaping () -> Void) {
        self.init(content: content, label: { Text(verbatim: title) }, primaryAction: primaryAction)
    }

    // SKIP @bridge
    public init(bridgedContent: any View, bridgedLabel: any View, primaryAction: (() -> Void)?) {
        self.content = ComposeBuilder.from { bridgedContent }
        if let primaryAction {
            self.label = ComposeBuilder.from { bridgedLabel }
            self.primaryAction = primaryAction
        } else {
            #if SKIP
            self.label = ComposeBuilder(view: Button(action: { self.toggleMenu() }, label: { bridgedLabel }))
            #else
            self.label = ComposeBuilder.from { bridgedLabel }
            #endif
            self.primaryAction = nil
        }
    }

    #if SKIP
    @Composable override func Render(context: ComposeContext) {
        let contentContext = context.content()
        let isEnabled = EnvironmentValues.shared.isEnabled
        ComposeContainer(eraseAxis: true, modifier: context.modifier) { modifier in
            Box(modifier: modifier) {
                if let primaryAction {
                    let primaryActionModifier = Modifier.combinedClickable(
                        enabled = isEnabled,
                        onLongClick = { toggleMenu() },
                        onClick = primaryAction
                    )
                    Button.RenderTextButton(label: label, context: context.content(modifier: primaryActionModifier))
                } else {
                    label.Compose(context: contentContext)
                }
                if isEnabled {
                    toggleMenu = Self.RenderDropdownMenu(content: content, context: contentContext)
                } else {
                    toggleMenu = {}
                }
            }
        }
    }

    @Composable static func RenderDropdownMenu(content: ComposeBuilder, context: ComposeContext) -> () -> Void {
        // We default to displaying our own content, but if the user selects a nested menu we can present
        // that instead. The nested menu selection is cleared on dismiss
        let isMenuExpanded = remember { mutableStateOf(false) }
        let nestedMenu = remember { mutableStateOf<Menu?>(nil) }
        let coroutineScope = rememberCoroutineScope()
        let toggleMenu = {
            nestedMenu.value = nil
            isMenuExpanded.value = !isMenuExpanded.value
        }
        let replaceMenu: (Menu?) -> Void = { menu in
            coroutineScope.launch {
                delay(200) // Allow menu item selection animation to be visible
                isMenuExpanded.value = false
                delay(100) // Otherwise we see a flash of the primary menu on nested menu dismiss
                nestedMenu.value = nil
                if let menu {
                    nestedMenu.value = menu
                    isMenuExpanded.value = true
                }
            }
        }
        // Its own window: positions in it must not get an enclosing sheet's translation
        WithoutPresentationTranslation {
            DropdownMenu(expanded: isMenuExpanded.value, onDismissRequest: {
                isMenuExpanded.value = false
                coroutineScope.launch {
                    delay(100) // Otherwise we see a flash of the primary menu on nested menu dismiss
                    nestedMenu.value = nil
                }
            }) {
                var placement = EnvironmentValues.shared._placement
                EnvironmentValues.shared.setValues {
                    placement.remove(ViewPlacement.toolbar) // Menus popovers are displayed outside the toolbar context
                    $0.set_placement(placement)
                    return ComposeResult.ok
                } in: {
                    let renderables = (nestedMenu.value?.content ?? content).Evaluate(context: context, options: 0)
                    Self.RenderDropdownMenuItems(for: renderables, context: context, replaceMenu: replaceMenu)
                }
            }
        }
        return toggleMenu
    }

    /// - Parameter isEnabled: Whether selectable items can be chosen. Disabled items are shown dimmed.
    /// - Parameter marksSelection: Whether these are a `Picker`'s options, so that a tagged button leaves room for a
    ///     checkmark. `ForEach` tags every item with its id, so a tag alone does not make a menu button an option.
    /// - Parameter onSelectTag: When set, the items are a `Picker`'s options: an item that carries a tag but is not a
    ///     `Button` is a selectable option, marked when its tag equals `selection`, and choosing it passes its tag here.
    @Composable static func RenderDropdownMenuItems(for renderables: kotlin.collections.List<Renderable>, selection: Hashable? = nil, marksSelection: Bool = false, isEnabled: Bool = true, onSelectTag: ((Any?) -> Void)? = nil, context: ComposeContext, replaceMenu: (Menu?) -> Void) {
        var index = 0
        var previousEndsWithDivider = false
        for renderable in renderables {
            let isLast = index == renderables.size - 1
            index += 1
            var endsWithDivider = false
            var stripped = renderable.strip()
            if let shareLink = stripped as? ShareLink {
                shareLink.ComposeAction()
                stripped = shareLink.content
            } else if let link = stripped as? Link {
                link.ComposeAction()
                stripped = link.content
            }
            // Accessibility modifiers on a menu item live on the wrapping
            // `ModifiedContent`, not on `stripped`. Harvest them here so the
            // resulting Compose `DropdownMenuItem` carries the same test tag
            // and content description a regular Button would.
            let itemModifier = accessibilityModifier(for: renderable, context: context)
            if let onSelectTag, let tagModifier = TagModifier.on(content: renderable, role: .tag) {
                // A picker option, rendered as the picker's own menu renders it: the option view is the item's label, so
                // its own modifiers (including accessibility ones) render with it
                let tagValue = tagModifier.value
                let tintColor = Color(colorImpl: { MaterialTheme.colorScheme.onSurface })
                RenderDropdownMenuItem(for: ComposeBuilder.from { renderable.asView() }, context: context, tintColor: tintColor, isSelected: tagValue == selection, isEnabled: isEnabled) {
                    onSelectTag(tagValue)
                    replaceMenu(nil)
                }
            } else if let button = stripped as? Button {
                let isSelected: Bool?
                if marksSelection, let tagModifier = TagModifier.on(content: renderable, role: .tag) {
                    isSelected = tagModifier.value == selection
                } else {
                    isSelected = nil
                }
                let tintColor = Color(colorImpl: { button.role == .destructive ? MaterialTheme.colorScheme.error : MaterialTheme.colorScheme.onSurface })
                RenderDropdownMenuItem(for: button.label, context: context, modifier: itemModifier, tintColor: tintColor, isSelected: isSelected, isEnabled: isEnabled) {
                    button.action()
                    replaceMenu(nil)
                }
            } else if let text = stripped as? Text {
                DropdownMenuItem(text: { text.Render(context: context) }, onClick: {}, modifier: itemModifier, enabled: false)
            } else if let section = stripped as? Section {
                if let header = section.header {
                    DropdownMenuItem(text: { header.Compose(context: context) }, onClick: {}, modifier: itemModifier, enabled: false)
                }
                let sectionRenderables = section.content.Evaluate(context: context, options: 0)
                RenderDropdownMenuItems(for: sectionRenderables, selection: selection, marksSelection: marksSelection, isEnabled: isEnabled, onSelectTag: onSelectTag, context: context, replaceMenu: replaceMenu)
                Divider().Compose(context: context)
                endsWithDivider = true
            } else if let menu = stripped as? Menu {
                if let button = menu.label.Evaluate(context: context, options: 0).firstOrNull()?.strip() as? Button {
                    RenderDropdownMenuItem(for: button.label, context: context, modifier: itemModifier) {
                        replaceMenu(menu)
                    }
                }
            } else if let picker = stripped as? Picker<Any>, Self.isInlineMenuPicker(renderable) {
                // As in SwiftUI, a picker in a menu shows its options inline, set apart from the other items
                if index > 1 && !previousEndsWithDivider {
                    Divider().Compose(context: context)
                }
                let isPickerDisabled = renderable.forEachModifier { ($0 as? DisabledModifier)?.disabled } ?? false
                picker.RenderInlineMenuItems(context: context, isEnabled: isEnabled && !isPickerDisabled, replaceMenu: replaceMenu)
                if !isLast {
                    Divider().Compose(context: context)
                    endsWithDivider = true
                }
            } else {
                // Dividers are also supported... maybe other view types?
                renderable.Render(context: context)
                endsWithDivider = stripped is Divider
            }
            previousEndsWithDivider = endsWithDivider
        }
    }

    /// Whether a picker in a menu shows its options inline: only with the automatic picker style, set on the picker or
    /// inherited. A picker with an explicit style keeps rendering as its own control.
    @Composable private static func isInlineMenuPicker(_ renderable: Renderable) -> Bool {
        let style = renderable.forEachModifier { ($0 as? PickerStyleModifier)?.style } ?? EnvironmentValues.shared._pickerStyle ?? PickerStyle.automatic
        return style == PickerStyle.automatic
    }

    /// Walks `renderable`'s modifier chain and composes the `Modifier`
    /// transform from every `.accessibility`-role `RenderModifier` (i.e.
    /// `.accessibilityIdentifier(_:)`, `.accessibilityLabel(_:)`, etc.) so
    /// it can be applied to a raw Compose element. `forEachModifier` yields
    /// outermost-first; we collect into a list and apply in reverse so the
    /// outermost ends up wrapping the inner ones — matching how a normal
    /// `Renderable.Render` would build the chain.
    @Composable private static func accessibilityModifier(for renderable: Renderable, context: ComposeContext) -> Modifier {
        var collected: [RenderModifier] = []
        let _: Bool? = renderable.forEachModifier { (mod: ModifierProtocol) -> Bool? in
            if let renderMod = mod as? RenderModifier, renderMod.role == .accessibility {
                collected.append(renderMod)
            }
            return nil
        }
        var modifier: Modifier = Modifier
        for renderMod in collected.reversed() {
            if let modAction = renderMod.modifierAction {
                var ctx = context
                ctx.modifier = modifier
                modifier = modAction(ctx)
            }
        }
        return modifier
    }

    @Composable private static func RenderDropdownMenuItem(for view: ComposeBuilder, context: ComposeContext, modifier: Modifier = Modifier, tintColor: Color? = nil, isSelected: Bool? = nil, isEnabled: Bool = true, action: () -> Void) {
        let renderables = view.Evaluate(context: context, options: 0)
        let label = renderables.firstOrNull()?.strip() as? Label
        if let isSelected {
            let selectedIcon: @Composable () -> Void
            if isSelected {
                selectedIcon = { Icon(imageVector: Icons.Outlined.Check, contentDescription: "selected") }
            } else {
                selectedIcon = {}
            }
            if let label {
                DropdownMenuItem(text: { label.RenderTitle(context: context, titleColor: tintColor) }, leadingIcon: selectedIcon, trailingIcon: { label.RenderImage(context: context, imageColor: tintColor) }, onClick: action, modifier: modifier, enabled: isEnabled)
            } else {
                DropdownMenuItem(text: {
                    EnvironmentValues.shared.setValues{
                        $0.set_foregroundStyle(tintColor)
                        return ComposeResult.ok
                    } in: {
                        for renderable in renderables {
                            renderable.Render(context: context)
                        }
                    }
                }, leadingIcon: selectedIcon, onClick: action, modifier: modifier, enabled: isEnabled)
            }
        } else {
            if let label {
                DropdownMenuItem(text: { label.RenderTitle(context: context, titleColor: tintColor) }, trailingIcon: { label.RenderImage(context: context, imageColor: tintColor) }, onClick: action, modifier: modifier, enabled: isEnabled)
            } else {
                DropdownMenuItem(text: {
                    EnvironmentValues.shared.setValues {
                        $0.set_foregroundStyle(tintColor)
                        return ComposeResult.ok
                    } in: {
                        for renderable in renderables {
                            renderable.Render(context: context)
                        }
                    }
                }, onClick: action, modifier: modifier, enabled: isEnabled)
            }
        }
    }
    #else
    public var body: some View {
        stubView()
    }
    #endif
}

public struct MenuStyle: RawRepresentable, Equatable {
    public let rawValue: Int

    public init(rawValue: Int) {
        self.rawValue = rawValue
    }

    public static let automatic = MenuStyle(rawValue: 0) // For bridging
    public static let button = MenuStyle(rawValue: 1) // For bridging
}

public struct MenuActionDismissBehavior: RawRepresentable, Equatable {
    public let rawValue: Int

    public init(rawValue: Int) {
        self.rawValue = rawValue
    }

    public static let automatic = MenuActionDismissBehavior(rawValue: 0) // For bridging
    public static let enabled = MenuActionDismissBehavior(rawValue: 0) // For bridging
    @available(*, unavailable)
    public static let disabled = MenuActionDismissBehavior(rawValue: 1) // For bridging
}

public struct MenuOrder: RawRepresentable, Equatable, Hashable {
    public let rawValue: Int

    public init(rawValue: Int) {
        self.rawValue = rawValue
    }

    public static let automatic = MenuOrder(rawValue: 0) // For bridging
    @available(*, unavailable)
    public static let priority = MenuOrder(rawValue: 1) // For bridging
    public static let fixed = MenuOrder(rawValue: 2) // For bridging
}

extension View {
    public func menuStyle(_ style: MenuStyle) -> any View {
        return self
    }

    // SKIP @bridge
    public func menuStyle(bridgedStyle: Int) -> any View {
        return menuStyle(MenuStyle(rawValue: bridgedStyle))
    }

    public func menuActionDismissBehavior(_ behavior: MenuActionDismissBehavior) -> any View {
        return self
    }

    // SKIP @bridge
    public func menuActionDismissBehavior(bridgedBehavior: Int) -> any View {
        return menuActionDismissBehavior(MenuActionDismissBehavior(rawValue: bridgedBehavior))
    }

    @available(*, unavailable)
    public func menuIndicator(_ visibility: Visibility) -> some View {
        return self
    }

    public func menuOrder(_ order: MenuOrder) -> any View {
        return self
    }

    // SKIP @bridge
    public func menuOrder(bridgedOrder: Int) -> any View {
        return menuOrder(MenuOrder(rawValue: bridgedOrder))
    }
}

/*
//@available(iOS 14.0, macOS 11.0, tvOS 17.0, *)
//@available(watchOS, unavailable)
//extension Menu where Label == MenuStyleConfiguration.Label, Content == MenuStyleConfiguration.Content {
//
//    /// Creates a menu based on a style configuration.
//    ///
//    /// Use this initializer within the ``MenuStyle/makeBody(configuration:)``
//    /// method of a ``MenuStyle`` instance to create an instance of the menu
//    /// being styled. This is useful for custom menu styles that modify the
//    /// current menu style.
//    ///
//    /// For example, the following code creates a new, custom style that adds a
//    /// red border around the current menu style:
//    ///
//    ///     struct RedBorderMenuStyle: MenuStyle {
//    ///         func makeBody(configuration: Configuration) -> some View {
//    ///             Menu(configuration)
//    ///                 .border(Color.red)
//    ///         }
//    ///     }
//    ///
//    public init(_ configuration: MenuStyleConfiguration) { fatalError() }
//}
//
///// A type that applies standard interaction behavior and a custom appearance
///// to all menus within a view hierarchy.
/////
///// To configure the current menu style for a view hierarchy, use the
///// ``View/menuStyle(_:)`` modifier.
//@available(iOS 14.0, macOS 11.0, tvOS 17.0, *)
//@available(watchOS, unavailable)
//public protocol MenuStyle {
//
//    /// A view that represents the body of a menu.
//    associatedtype Body : View
//
//    /// Creates a view that represents the body of a menu.
//    ///
//    /// - Parameter configuration: The properties of the menu.
//    ///
//    /// The system calls this method for each ``Menu`` instance in a view
//    /// hierarchy where this style is the current menu style.
//    @ViewBuilder func makeBody(configuration: Self.Configuration) -> Self.Body
//
//    /// The properties of a menu.
//    typealias Configuration = MenuStyleConfiguration
//}

/// A configuration of a menu.
///
/// Use the ``Menu/init(_:)`` initializer of ``Menu`` to create an
/// instance using the current menu style, which you can modify to create a
/// custom style.
///
/// For example, the following code creates a new, custom style that adds a red
/// border to the current menu style:
///
///     struct RedBorderMenuStyle: MenuStyle {
///         func makeBody(configuration: Configuration) -> some View {
///             Menu(configuration)
///                 .border(Color.red)
///         }
///     }
@available(iOS 14.0, macOS 11.0, tvOS 17.0, *)
@available(watchOS, unavailable)
public struct MenuStyleConfiguration {

    /// A type-erased label of a menu.
    public struct Label : View {

        /// The type of view representing the body of this view.
        ///
        /// When you create a custom view, Swift infers this type from your
        /// implementation of the required ``View/body-swift.property`` property.
        public typealias Body = NeverView
        public var body: Body { fatalError() }
    }

    /// A type-erased content of a menu.
    public struct Content : View {

        /// The type of view representing the body of this view.
        ///
        /// When you create a custom view, Swift infers this type from your
        /// implementation of the required ``View/body-swift.property`` property.
        public typealias Body = NeverView
        public var body: Body { fatalError() }
    }
}
*/
#endif
