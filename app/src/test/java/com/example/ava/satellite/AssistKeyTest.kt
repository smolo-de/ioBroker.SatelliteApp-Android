package com.example.ava.satellite

import android.content.Intent
import com.example.ava.display.port.Clock
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.ui.voice.VoiceStrings
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** WP7 (docs/ARCHITECTURE.md §7.3): the decision of the assist key, the intent check and the history trigger. */
class AssistKeyTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val idle = VoiceUiState(phase = Phase.Idle)

    @Test
    fun every_row_of_the_table() {
        // satellite not running: start it (the voice state does not matter)
        assertEquals(AssistAction.START_SATELLITE, assistAction(running = false, voice = VoiceUiState(), locked = false))
        assertEquals(AssistAction.START_SATELLITE, assistAction(running = false, voice = idle, locked = true))
        // running, connected, idle: a request
        assertEquals(AssistAction.REQUEST, assistAction(true, idle, false))
        // no voice session: the hint only
        assertEquals(AssistAction.SHOW, assistAction(true, VoiceUiState(phase = Phase.NotConnected), false))
        // muted (idle shows MicOff; while a request runs only micMuted) or locked: no request
        assertEquals(AssistAction.SHOW, assistAction(true, VoiceUiState(phase = Phase.MicOff, micMuted = true), false))
        assertEquals(AssistAction.SHOW, assistAction(true, VoiceUiState(phase = Phase.Replying, micMuted = true), false))
        assertEquals(AssistAction.SHOW, assistAction(true, idle, locked = true))
        assertEquals(AssistAction.SHOW, assistAction(true, idle.copy(ringing = true), locked = true))
        // a request is active: what a wake word would do now
        assertEquals(AssistAction.SHOW, assistAction(true, VoiceUiState(phase = Phase.Listening), false))
        assertEquals(AssistAction.SHOW, assistAction(true, VoiceUiState(phase = Phase.Thinking), false))
        assertEquals(AssistAction.REQUEST, assistAction(true, VoiceUiState(phase = Phase.Replying), false))
        assertEquals(AssistAction.REQUEST, assistAction(true, VoiceUiState(phase = Phase.Error), false))
        // a ringing timer: stopped, as by the wake word
        assertEquals(AssistAction.STOP_TIMER, assistAction(true, idle.copy(ringing = true), false))
    }

    @Test
    fun an_assist_intent_is_taken_once() {
        assertTrue(isAssistLaunch(Intent.ACTION_ASSIST, Intent.FLAG_ACTIVITY_NEW_TASK, restored = false))
        assertFalse(isAssistLaunch(Intent.ACTION_ASSIST, 0, restored = true), "recreate: not again")
        assertFalse(
            isAssistLaunch(Intent.ACTION_ASSIST, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY, restored = false),
            "from the recents screen: not again",
        )
        assertFalse(isAssistLaunch(Intent.ACTION_MAIN, 0, restored = false))
        assertFalse(isAssistLaunch(null, 0, restored = false))
    }

    private fun TestScope.controller(va: VoiceAssistant, history: VoiceHistoryStore) = VoiceUiController(
        scope = backgroundScope,
        clock = Clock { testScheduler.currentTime },
        activity = va.activity,
        replyPlaying = flowOf(false),
        cancelVoice = { va.cancelAssistant() },
        fireConfirm = {},
        history = history,
    )

    @Test
    fun the_history_names_the_assist_key() = runTest {
        val va = VoiceAssistant(backgroundScope.coroutineContext, StubVoiceInput(), StubVoiceOutput())
        val history = VoiceHistoryStore(tmp.newFolder("history"), io = kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = controller(va, history)
        va.start()
        va.onConnected()
        runCurrent()

        suspend fun request(assist: Boolean) {
            if (assist) controller.markAssist()
            va.wakeAssistant()
            runCurrent()
            va.cancelAssistant()
            runCurrent()
        }

        request(assist = true)
        assertEquals(VoiceTrigger.ASSIST, history.entries.value.first().trigger)
        request(assist = false)
        assertEquals(VoiceTrigger.BUTTON, history.entries.value.first().trigger, "the mark is taken once")
        // a mark whose request never started (e.g. already listening) does not name a later tap
        controller.markAssist()
        runCurrent()
        advanceTimeBy(VoiceUiController.ASSIST_MARK_MS + 1)
        request(assist = false)
        assertEquals(VoiceTrigger.BUTTON, history.entries.value.first().trigger)

        assertEquals("Assistenten-Taste", VoiceStrings.DE.trigger(VoiceTrigger.ASSIST))
        assertEquals("Assist key", VoiceStrings.EN.trigger(VoiceTrigger.ASSIST))
        assertEquals("Taste", VoiceStrings.DE.trigger(VoiceTrigger.BUTTON))
        va.close()
    }
}
