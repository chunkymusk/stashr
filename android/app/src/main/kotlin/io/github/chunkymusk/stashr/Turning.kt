package io.github.chunkymusk.stashr

/**
 * Notices when the phone is turned, from the angle its sensor reports. Only an actual turn counts:
 * someone who taps "Full screen" while holding the phone upright stays in full screen.
 */
class Turning(private val onTurn: (sideways: Boolean) -> Unit) {
    private var sideways: Boolean? = null

    /** 0 is upright, 90 and 270 are sideways, -1 is lying flat. In between, nothing changes. */
    fun angle(degrees: Int) {
        val now = when (degrees) {
            in 60..120, in 240..300 -> true
            in 0..25, in 335..359 -> false
            else -> return
        }
        val before = sideways
        sideways = now
        if (before != now && (now || before == true)) onTurn(now)
    }

    fun reset() {
        sideways = null
    }
}
