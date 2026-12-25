package cn.dkarbon.enroute.data

import java.util.concurrent.atomic.AtomicInteger

/**
 * Monotonic generation for the single in-memory URP session.
 *
 * Async work (cold-start restore, silent renewal, manual login) captures a snapshot before it
 * suspends and may only publish its result while that snapshot is still current. A manual login,
 * total wipe, or explicit clear advances the generation, so an older restore/renewal can never
 * overwrite a newer login state. Pure JVM: covered by SessionEpochTest.
 */
class SessionEpoch {
    private val generation = AtomicInteger(0)

    /** Advances the generation and returns the new token. */
    fun begin(): Int = generation.incrementAndGet()

    fun snapshot(): Int = generation.get()

    fun isCurrent(token: Int): Boolean = generation.get() == token
}
