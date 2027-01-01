package org.opensense.core

import org.junit.Assert.*
import org.junit.Test
import org.opensense.core.control.StartSound
import org.opensense.core.control.StartSound.Step
import org.opensense.core.model.LiveMedia

class StartSoundTest {
    private val all = setOf(0, 1, 2, 3, 4)
    private fun on(source: Int?, have: Set<Int> = all) = LiveMedia(source = source, availableSources = have)
    private val bluetooth = Step.Switch(3)

    @Test fun radioBecomesBluetoothOnce() { val s = StartSound { 3 }; s.begin(0)
        assertEquals(bluetooth, s.step(on(4), 0)); assertNull("gives the car time", s.step(on(4), 2_000)); assertNull(s.step(on(3), 4_000))
        assertNull("the driver went back to the radio", s.step(on(4), 60_000)); assertNull(s.step(on(4), 80_000)) }
    @Test fun aShortDropKeepsWhatTheDriverChose() { val s = StartSound { 3 }; s.begin(0); s.step(on(4), 0); s.step(on(3), 2_000); s.step(on(4), 60_000); s.end(70_000)
        s.begin(90_000); assertNull(s.step(on(4), 90_000)); s.end(100_000)
        s.begin(100_000 + StartSound.SAME_DRIVE); assertEquals("a new drive", bluetooth, s.step(on(4), 100_000 + StartSound.SAME_DRIVE)) }
    @Test fun aRestartStraightAwayStillSwitches() { val s = StartSound { 3 }; s.begin(0); s.step(on(4), 0); s.step(on(3), 2_000); s.end(5_000); s.begin(15_000); assertEquals(bluetooth, s.step(on(4), 15_000)) }
    @Test fun waitsUntilThePhoneCanPlay() { val s = StartSound { 3 }; s.begin(0); assertNull(s.step(on(4, setOf(1, 4)), 0)); assertNull(s.step(on(4, setOf(1, 4)), 10_000)); assertEquals(bluetooth, s.step(on(4), 12_000)) }
    @Test fun asksWhenTheCarDoesNotSayWhatPlays() { val s = StartSound { 3 }; s.begin(0); assertEquals(Step.Ask, s.step(null, 0)); assertNull(s.step(null, 2_000)); assertEquals(Step.Ask, s.step(null, 6_000)); assertEquals(bluetooth, s.step(on(4), 12_000)) }
    @Test fun givesUpQuietly() { val s = StartSound { 3 }; s.begin(0); assertEquals(3, (0L..120_000L step 2_000).count { s.step(on(4), it) != null }) }
    @Test fun whatTheDriverPicksMeanwhileWins() { val s = StartSound { 3 }; s.begin(0); s.driverChose(); assertNull(s.step(on(1), 2_000)) }
    @Test fun anySourceCanBeTheOne() { val usb = StartSound { 1 }; usb.begin(0); assertEquals(Step.Switch(1), usb.step(on(3), 0)); val radio = StartSound { 4 }; radio.begin(0); assertEquals(Step.Switch(4), radio.step(on(3), 0)); assertNull(radio.step(on(4), 2_000)) }
    @Test fun leavesTheCarAloneWhenAsked() { val s = StartSound { null }; s.begin(0); assertNull(s.step(on(4), 0)); assertNull(s.step(null, 9_000)) }
}
