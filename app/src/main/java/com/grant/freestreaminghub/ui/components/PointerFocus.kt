package com.grant.freestreaminghub.ui.components

/**
 * On the TV, moving onto a top-bar tab or a Settings section opens it (there's no pointer). The
 * desktop app's mouse also moves focus by pointing, and opening things just because the pointer
 * passed over them felt wonky (Grant, 2026-11-21), so there they open on click instead.
 * The desktop app sets [fromPointer]; on the TV it's always false.
 */
object PointerFocus {
    /** True when focus just moved because of the mouse pointer (desktop only). */
    var fromPointer: () -> Boolean = { false }
}
