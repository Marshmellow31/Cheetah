package org.opensense.core.control

import org.opensense.core.model.LiveMedia

/**
 * Puts the car on the sound the driver wants when it starts, because the head unit often comes up on the radio.
 * It acts once for each start and then leaves the choice alone: what the driver picks later wins, also after
 * the connection drops for a moment on the way. Times are in milliseconds.
 */
class StartSound(private val wanted: () -> Int?) {
    sealed interface Step { data object Ask : Step; data class Switch(val source: Int) : Step }

    private var began = 0L; private var left = 0L; private var next = 0L; private var tries = 0; private var asks = 0
    private var done = true; private var reached = false; private var otherChosen = false

    fun begin(now: Long) { began = now; next = 0; tries = 0; asks = 0; reached = otherChosen && now - left < SAME_DRIVE; done = reached }
    fun end(now: Long) { if (reached || !done) left = now }
    /** The driver picked something in the app. */
    fun driverChose() { if (!done) { done = true; reached = true } }

    fun step(media: LiveMedia?, now: Long): Step? {
        val want = wanted() ?: run { done = true; reached = false; otherChosen = false; return null }
        val source = media?.source
        if (done) { if (reached && source != null) otherChosen = source != want; return null }
        if (source == want) { done = true; reached = true; otherChosen = false; return null }
        if (now - began > GIVE_UP || tries >= TRIES && now >= next) { done = true; return null }
        if (now < next) return null
        if (source == null) { if (asks++ >= ASKS) return null; next = now + PAUSE; return Step.Ask }
        // The phone's own sound can take a while to join after the car wakes up.
        if (media.availableSources.isNotEmpty() && want !in media.availableSources) return null
        tries++; next = now + PAUSE
        return Step.Switch(want)
    }
    companion object { const val GIVE_UP = 90_000L; const val PAUSE = 6_000L; const val TRIES = 3; const val ASKS = 4; const val SAME_DRIVE = 300_000L }
}
