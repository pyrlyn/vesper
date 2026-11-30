package vesper.host

import vesper.grid.LinkId

/**
 * The pure half of the link gesture both hosts share: while the open modifier (Cmd on macOS, Ctrl
 * on Windows) is held the link under the pointer is underlined, and a modified press on a link
 * opens it and is never the program's, its drag and release included. The view looks the link up
 * and runs the result against the session.
 */
public class LinkGesture {
    /** The link the view last told the session to underline. */
    public var hovered: LinkId? = null
        private set

    /** Whether the left button went down on a link: its drags and release belong to the gesture. */
    public var clicking: Boolean = false
        private set

    /**
     * Points the hover at [under]: the link under the pointer while the modifier is held, null off a
     * link, without the modifier or outside the view. True when the session must be told. A sweep
     * may have freed the cached id and handed it to another link, so only "none, and still none"
     * skips telling it.
     */
    public fun hover(under: LinkId?): Boolean {
        if (under == null && hovered == null) return false
        hovered = under
        return true
    }

    /** A modified left press landed on a link. */
    public fun press() {
        clicking = true
    }

    /** A left release; true when it ends a link press and goes nowhere else. */
    public fun release(): Boolean {
        val was = clicking
        clicking = false
        return was
    }
}
