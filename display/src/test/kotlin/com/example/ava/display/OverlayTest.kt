package com.example.ava.display

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OverlayTest {
    private fun ev(id: String, event: String, vararg extra: Pair<String, String>) =
        Event(DisplayEvents.OVERLAY, linkedMapOf("id" to id, "event" to event, *extra))

    private fun Harness.text(id: String, seconds: Int = 0, severity: Int = 1) = call(
        "overlay_text", "id" to id, "title" to "Hinweis", "text" to "Waschmaschine fertig", "severity" to severity,
        "seconds" to seconds,
    )

    private fun Harness.ask(id: String, seconds: Int = 60) = call(
        "overlay_ask", "id" to id, "title" to "Frage", "text" to "Licht aus?", "answers" to listOf("Ja", "Nein"),
        "seconds" to seconds,
    )

    @Test
    fun `a text overlay shows and goes with a tap`() = runTest {
        val h = Harness(this)
        h.text("a1b2")
        val o = assertIs<Overlay.Text>(h.core.overlay.value)
        assertEquals("a1b2", o.id)
        assertEquals("Hinweis", o.title)
        assertEquals("Waschmaschine fertig", o.text)
        assertEquals(Overlay.Severity.WARNING, o.severity)
        assertNull(o.untilMs)
        assertEquals(listOf(ev("a1b2", "shown")), h.take())
        h.core.dismissOverlay()
        assertNull(h.core.overlay.value)
        assertEquals(listOf(ev("a1b2", "closed")), h.take())
        h.core.dismissOverlay()
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `a question is answered by index`() = runTest {
        val h = Harness(this)
        h.ask("q1")
        val o = assertIs<Overlay.Ask>(h.core.overlay.value)
        assertEquals(listOf("Ja", "Nein"), o.answers)
        h.take()
        h.core.answerOverlay(2)
        assertIs<Overlay.Ask>(h.core.overlay.value)
        h.core.answerOverlay(1)
        assertNull(h.core.overlay.value)
        assertEquals(listOf(ev("q1", "answer", "index" to "1")), h.take())
    }

    @Test
    fun `overlay_hide takes it away without an event, a new one with the same id replaces it`() = runTest {
        val h = Harness(this)
        h.text("x")
        h.ask("y")
        assertEquals("y", h.core.overlay.value!!.id)
        h.text("x", severity = 2)
        assertEquals(Overlay.Severity.ALERT, (h.core.overlay.value as Overlay.Text).severity)
        h.take()
        h.call("overlay_hide", "id" to "x")
        assertEquals("y", h.core.overlay.value!!.id)
        h.call("overlay_hide", "id" to "y")
        assertNull(h.core.overlay.value)
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `an overlay with a time goes by itself 2 s after it`() = runTest {
        val h = Harness(this)
        h.text("t", seconds = 10)
        assertEquals(h.now + 12_000, h.core.overlay.value!!.untilMs)
        advanceTimeBy(11_999)
        runCurrent()
        assertEquals("t", h.core.overlay.value?.id)
        advanceTimeBy(2)
        assertNull(h.core.overlay.value)
        assertEquals(listOf(ev("t", "shown")), h.take())
    }

    @Test
    fun `an id that is not 1 to 40 letters or digits is ignored, severity out of range is info`() = runTest {
        val h = Harness(this)
        h.text("")
        h.text("a-b")
        h.text("x".repeat(41))
        assertNull(h.core.overlay.value)
        h.text("ok", severity = 9)
        assertEquals(Overlay.Severity.INFO, (h.core.overlay.value as Overlay.Text).severity)
    }

    @Test
    fun `no question behind the lock`() = runTest {
        val h = Harness(this)
        val hash = ScreenLock.sha256Hex("satellite-display:1234")
        h.call("lock_config", "enabled" to true, "pin_hash" to hash, "length" to 4, "mode" to 2, "minutes" to 5)
        h.take()
        h.ask("q")
        assertNull(h.core.overlay.value)
        assertEquals(listOf(ev("q", "failed", "error" to "locked")), h.take())
        // a text is fine
        h.text("t")
        assertEquals("t", h.core.overlay.value?.id)
        h.core.enterPin("1234")
        h.ask("q2")
        h.take()
        h.core.lockNow()
        assertEquals("t", h.core.overlay.value?.id)
        assertEquals(listOf(h.lockEvent(true, 0), ev("q2", "closed")), h.take())
    }
}
