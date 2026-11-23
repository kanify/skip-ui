// Copyright 2025–2026 Skip
// SPDX-License-Identifier: MPL-2.0
#if !SKIP_BRIDGE

/// Support for bridged`SwiftUI.@Environment`.
///
/// The Compose side manages object lifecycles, so we hold references to the native value.
/// Environment values are not necessarily bridged or bridgable, so we use an opaque pointer.
/// This support object is placed in the Compose environment.
// SKIP @bridge
public final class EnvironmentSupport {
    /// Supply a Swift pointer to an object that holds the environment value and a block to release the object on finalize.
    // SKIP @bridge
    public init(valueHolder: Int64) {
        self.valueHolder = valueHolder
        self.builtinValue = nil
    }

    // SKIP @bridge
    public init(builtinValue: Any?) {
        self.builtinValue = builtinValue
        self.valueHolder = Int64(0)
    }

    #if SKIP
    deinit {
        if valueHolder != Int64(0) {
            valueHolder = Swift_release(valueHolder)
        }
    }

    /// - Seealso `SkipSwiftUI.Environment`
    // SKIP EXTERN
    private func Swift_release(Swift_valueHolder: Int64) -> Int64

    /// Whether two native value holders hold the same value: equal when the value is `Equatable`,
    /// the same instance when it is a class reference. Returns `1` or `0`.
    ///
    /// - Seealso `SkipSwiftUI.Environment`
    // SKIP EXTERN
    private func Swift_isSameValue(Swift_valueHolder: Int64, Swift_other: Int64) -> Int64

    // Compose decides whether a provided `CompositionLocal` changed with `equals`. A bridged
    // environment modifier builds a new support object every time it is evaluated, so without
    // value equality every re-evaluation looks like a change and invalidates every reader of
    // the key, however deep, even when the native value is the same.
    //
    // A native side without `Swift_isSameValue` (an older `SkipSwiftUI`) raises a link error
    // on the first call; that reads as "not the same", which is the previous behavior.
    // SKIP INSERT: override fun equals(other: Any?): Boolean {
    // SKIP INSERT:     if (this === other) return true
    // SKIP INSERT:     if (other !is EnvironmentSupport) return false
    // SKIP INSERT:     val lhs = valueHolder
    // SKIP INSERT:     val rhs = other.valueHolder
    // SKIP INSERT:     if (lhs == 0L || rhs == 0L) return lhs == rhs && builtinValue == other.builtinValue
    // SKIP INSERT:     if (lhs == rhs) return true
    // SKIP INSERT:     return try { Swift_isSameValue(lhs, rhs) != 0L } catch (t: Throwable) { false }
    // SKIP INSERT: }
    // SKIP INSERT: override fun hashCode(): Int {
    // SKIP INSERT:     // Equal supports may hold different pointers, so the pointer cannot be hashed.
    // SKIP INSERT:     return if (valueHolder == 0L) (builtinValue?.hashCode() ?: 0) else 1
    // SKIP INSERT: }
    #endif


    // SKIP @bridge
    public private(set) var valueHolder: Int64

    // SKIP @bridge
    public let builtinValue: Any?
}

#endif
