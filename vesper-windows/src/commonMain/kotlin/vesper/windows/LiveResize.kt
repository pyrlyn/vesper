package vesper.windows

/**
 * Whether a session's output is held while the user drags the window's border, as on macOS: the
 * shell hears of one size, the one the drag ends on, rather than reflowing at every step of it.
 * `WM_ENTERSIZEMOVE` starts a move as well as a resize, so only `WM_SIZING` holds the output.
 */
class LiveResize {
    private var inLoop = false

    var held = false
        private set

    /** `WM_ENTERSIZEMOVE`. */
    fun enter() {
        inLoop = true
    }

    /** `WM_SIZING`: true when output should pause now. */
    fun sizing(): Boolean {
        if (!inLoop || held) return false
        held = true
        return true
    }

    /** `WM_EXITSIZEMOVE`: true when the session should take the window's size and resume. */
    fun exit(): Boolean {
        inLoop = false
        val was = held
        held = false
        return was
    }
}
