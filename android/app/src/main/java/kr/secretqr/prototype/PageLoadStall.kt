package kr.secretqr.prototype

/** Tracks lack of progress only while a page is loading. All times are monotonic. */
internal class PageLoadStall {
    private var lastProgressAt: Long? = null
    private var progress = -1

    fun started(now: Long) {
        lastProgressAt = now
        progress = -1
    }

    fun progressed(value: Int, now: Long) {
        if (lastProgressAt == null) return
        if (value >= 100) {
            finished()
        } else if (value > progress) {
            progress = value
            lastProgressAt = now
        }
    }

    fun finished() {
        lastProgressAt = null
    }

    fun remaining(now: Long): Long? = lastProgressAt?.let { (STALL_TIMEOUT_MS - (now - it)).coerceAtLeast(0L) }

    companion object {
        const val STALL_TIMEOUT_MS = 4_000L
    }
}
