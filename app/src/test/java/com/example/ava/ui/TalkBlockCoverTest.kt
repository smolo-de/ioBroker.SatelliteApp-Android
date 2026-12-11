package com.example.ava.ui

import com.example.ava.satellite.CountdownPhase
import com.example.ava.satellite.ListeningBar
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.ui.satellite.clockLayout
import com.example.ava.ui.satellite.talkBlockCovered
import com.example.ava.ui.voice.RequestCardSize
import com.example.ava.ui.voice.requestCardReserve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WP8 follow-up: the request card never half covers the talk block of the clock page. */
class TalkBlockCoverTest {
    // the screenshot devices in design px: phone w411dp-h891dp (s 1.284), tablet w1280dp-h800dp (s 2.5)
    private val phone = clockLayout(320f, 694f, nowPlaying = false, timersShown = false)
    private val tablet = clockLayout(512f, 320f, nowPlaying = false, timersShown = false)

    private val listening = VoiceUiState(
        phase = Phase.Listening,
        listening = ListeningBar(followUp = false, CountdownPhase.WaitingForSpeech, 0, 5_000),
    )
    private val thinking = VoiceUiState(phase = Phase.Thinking)

    @Test
    fun phonePortraitKeepsTheRing() {
        assertTrue(phone.stacked)
        assertTrue(phone.talkBottom > 170f)
        assertFalse(talkBlockCovered(phone, requestCardReserve(listening)))
        assertFalse(talkBlockCovered(phone, requestCardReserve(thinking)))
        // with timers and the now-playing bar the ring moves up, still free
        val busy = clockLayout(320f, 694f, nowPlaying = true, timersShown = true)
        assertFalse(talkBlockCovered(busy, requestCardReserve(listening)))
    }

    @Test
    fun tabletLandscapeStackedHidesTheRing() {
        assertTrue(tablet.stacked)
        assertTrue(tablet.talkBottom < 20f)
        assertTrue(talkBlockCovered(tablet, requestCardReserve(listening)))
        assertTrue(talkBlockCovered(tablet, requestCardReserve(thinking)))
    }

    @Test
    fun sideBySideByTheNumbers() {
        // a low, wide screen: the ring beside the time, right of the centre, but still above the centred card
        for (w in listOf(400f, 480f, 800f, 1200f)) {
            val low = clockLayout(w, 240f, nowPlaying = false, timersShown = false)
            assertFalse(low.stacked)
            assertTrue(low.talkBottom < RequestCardSize.OTHER)
            assertTrue("w=$w", talkBlockCovered(low, requestCardReserve(thinking)))
        }
        // a card far away from the block (a small card on a very wide screen, numbers only) covers nothing
        val wide = clockLayout(3000f, 240f, nowPlaying = false, timersShown = false)
        assertFalse(wide.stacked)
        assertFalse(talkBlockCovered(wide.copy(font = 400f), 80f))
    }

    @Test
    fun noCardNoHiding() {
        assertNull(requestCardReserve(VoiceUiState()))
        assertNull(requestCardReserve(listening.copy(conversationShown = true)))
        assertFalse(talkBlockCovered(tablet, requestCardReserve(VoiceUiState())))
        assertFalse(talkBlockCovered(tablet, requestCardReserve(listening.copy(conversationShown = true))))
        assertEquals(RequestCardSize.LISTENING, requestCardReserve(listening))
        assertEquals(RequestCardSize.OTHER, requestCardReserve(thinking))
        assertEquals(RequestCardSize.OTHER, requestCardReserve(VoiceUiState(phase = Phase.Error)))
    }
}
