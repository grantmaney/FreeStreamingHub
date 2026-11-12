package com.grant.freestreaminghub.ui.components

/**
 * The names of the buttons that on-screen hints mention ("OK to pause · Back to leave"). On the
 * TV they're the remote's buttons; the desktop app has its own copy of this file that names the
 * mouse and keyboard instead.
 */
object Keys {
    /** Select / play / pause. */
    const val OK = "OK"
    /** Holding [OK] (Multi-View: pick a box up to move it). */
    const val HOLD_OK = "hold OK"
    /** Go back one step. */
    const val BACK = "Back"
    /** Move around. */
    const val ARROWS = "arrows"
    /** Full-screen stream during a commercial: sound on/off for this break. */
    const val DOWN = "Down"
    /** Multi-View: open the games panel. */
    const val GAMES = "Up for games"
}
