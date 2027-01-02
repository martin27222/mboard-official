// WHAT: Ablauf einer Aufnahme: jede Geste, jeder Knopf, jeder Störfall des Plans, Abbruch nach jedem Schritt, späte Meldungen.
package io.github.martin27222.mboard.core

import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.core.VoiceEffect.Connect
import io.github.martin27222.mboard.core.VoiceEffect.Disconnect
import io.github.martin27222.mboard.core.VoiceEffect.DropRecording
import io.github.martin27222.mboard.core.VoiceEffect.Insert
import io.github.martin27222.mboard.core.VoiceEffect.RemoveInserted
import io.github.martin27222.mboard.core.VoiceEffect.SaveRecording
import io.github.martin27222.mboard.core.VoiceEffect.Send
import io.github.martin27222.mboard.core.VoiceEffect.StartRecording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VoiceFlowTest {
    private val prompts = listOf(VoicePrompt("sauber", "Sauber"), VoicePrompt("woertlich", "Wörtlich"))
    private val flow = VoiceFlow().apply {
        onAudioFound(false)
        onShown(isNewField = true)
    }

    private fun answer(prompts: List<VoicePrompt> = this.prompts) = flow.onServiceAnswer(VoiceContract.VERSION, true, prompts, "")

    private fun holding(): VoiceFlow = flow.apply { onHold(0) }

    private fun pinned(): VoiceFlow = holding().apply { onMove(0f, 1f) }

    private fun waiting(): VoiceFlow = pinned().apply {
        onInterrupted(2_000)
        onSaved(1, Saved.OK)
    }

    /** Ton gesendet, Auftrag 1 läuft. */
    private fun sent(): VoiceFlow = holding().apply {
        answer()
        onRelease(2_000)
        onSaved(1, Saved.OK)
    }

    private fun failed(): VoiceState.Failed = assertIs<VoiceState.Failed>(flow.state)

    // ---------------------------------------------------------------- Geste

    @Test
    fun `hold and release sends raw text`() {
        assertEquals(listOf(StartRecording(1), Connect), flow.onHold(0))
        assertEquals(emptyList(), answer())
        assertEquals(listOf(SaveRecording(1)), flow.onRelease(2_000))
        assertEquals(listOf(Send(1, null)), flow.onSaved(1, Saved.OK))
    }

    @Test
    fun `ready without prompts sends raw text`() {
        holding()
        assertEquals(emptyList(), answer(emptyList()))
        assertEquals(listOf(SaveRecording(1)), flow.onRelease(2_000))
        assertEquals(listOf(Send(1, null)), flow.onSaved(1, Saved.OK))
    }

    @Test
    fun `not set up keeps its reason when the cut recording is empty`() {
        holding()
        assertEquals(listOf(SaveRecording(1), Disconnect), flow.onServiceAnswer(VoiceContract.VERSION, false, emptyList(), "Local: model missing"))
        flow.onSaved(1, Saved.NO_SOUND)
        assertEquals(VoiceFailure.NOT_SET_UP, failed().why)
        assertEquals("Local: model missing", failed().detail)
        assertEquals(listOf(VoiceAction.OPEN_APP, VoiceAction.DISCARD), actionsOf(flow.state))
        assertEquals(listOf(StartRecording(2), Connect), flow.onHold(5_000), "nach dem Einrichten gleich neu aufnehmen")
    }

    @Test
    fun `prompts that arrive after the recording start the job`() {
        holding().onRelease(2_000)
        assertEquals(emptyList(), flow.onSaved(1, Saved.OK))
        assertEquals(listOf(Send(1, null)), answer())
        assertEquals(emptyList(), answer()) // nur einmal
    }

    @Test
    fun `shorter than half a second does nothing`() {
        assertEquals(listOf(DropRecording, Disconnect), holding().onRelease(499))
        assertEquals(VoiceState.Idle, flow.state)
    }

    @Test
    fun `left discards on release, moving back keeps`() {
        holding().onMove(-1f, 0f)
        assertEquals(VoiceState.Holding(0, discards = true), flow.state)
        flow.onMove(-0.5f, 0f)
        assertEquals(VoiceState.Holding(0, discards = false), flow.state)
        flow.onMove(-1.2f, 0.4f)
        assertEquals(listOf(DropRecording, Disconnect), flow.onRelease(9_000))
        assertEquals(VoiceState.Idle, flow.state)
    }

    @Test
    fun `up pins, release goes on recording, more left than up does not pin`() {
        holding().onMove(-2f, 1.5f)
        assertIs<VoiceState.Holding>(flow.state)
        flow.onMove(-1f, 1.5f)
        assertEquals(emptyList(), flow.onRelease(9_000))
        assertEquals(emptyList(), flow.onHoldLost(9_000))
        assertEquals(VoiceState.Pinned(0, null), flow.state)
        assertTrue(flow.isRecording)
    }

    @Test
    fun `prompt button sends at once with that prompt`() {
        pinned()
        answer()
        assertEquals(listOf(SaveRecording(1)), flow.onPrompt("woertlich", 5_000))
        assertEquals(listOf(Send(1, "woertlich")), flow.onSaved(1, Saved.OK))
    }

    @Test
    fun `pinned can be sent and discarded`() {
        pinned()
        answer()
        assertEquals(listOf(SaveRecording(1)), flow.onAction(VoiceAction.SEND, 5_000))
        flow.onAction(VoiceAction.STOP, 5_100)
        flow.onAction(VoiceAction.DISCARD, 5_200)
        flow.onHold(6_000)
        flow.onMove(0f, 1f)
        assertEquals(listOf(DropRecording, Disconnect), flow.onAction(VoiceAction.DISCARD, 9_000))
        assertEquals(VoiceState.Idle, flow.state)
    }

    @Test
    fun `after ten minutes the recording is pinned and stopped`() {
        assertEquals(emptyList(), holding().onTick(599_999))
        assertEquals(listOf(SaveRecording(1)), flow.onTick(600_000))
        assertEquals(VoiceState.Pinned(0, 600_000), flow.state)
        assertEquals(emptyList(), flow.onTick(600_100))
        flow.onRelease(601_000)
        flow.onSaved(1, Saved.OK)
        answer()
        assertEquals(listOf(Send(1, null)), flow.onAction(VoiceAction.SEND, 700_000))
    }

    // ---------------------------------------------------------------- Störfälle

    @Test
    fun `hidden keyboard keeps the recording for later`() {
        assertEquals(listOf(SaveRecording(1), Disconnect), pinned().onHidden(3_000))
        assertEquals(VoiceState.Waiting, flow.state)
        flow.onSaved(1, Saved.OK)
        flow.onShown(isNewField = true)
        assertEquals(listOf(Connect), flow.onAction(VoiceAction.SEND, 9_000))
        assertEquals(listOf(Send(1, null)), answer())
    }

    @Test
    fun `lost touch keeps the recording, a short one is dropped`() {
        holding().onHoldLost(2_000)
        assertEquals(VoiceState.Waiting, flow.state)
        flow.onAction(VoiceAction.DISCARD, 2_100)
        flow.onHold(3_000)
        assertEquals(listOf(DropRecording, Disconnect), flow.onHoldLost(3_100))
    }

    @Test
    fun `recording found at start waits and is not overwritten`() {
        val restarted = VoiceFlow()
        assertEquals(emptyList(), restarted.onHold(0)) // noch nicht nachgesehen
        restarted.onAudioFound(true)
        assertEquals(VoiceState.Waiting, restarted.state)
        assertEquals(emptyList(), restarted.onHold(10))
        assertFalse(restarted.canRecord)
    }

    @Test
    fun `field changed before the text comes offers it instead of inserting, even if reported as the same field`() {
        for ((job, isNewField) in mapOf(1 to true, 2 to false)) {
            flow.onHold(0)
            answer()
            flow.onRelease(2_000)
            flow.onSaved(job, Saved.OK)
            flow.onShown(isNewField)
            assertEquals(listOf(Disconnect), flow.onResult(job, Outcome.TEXT, "Hallo", ""))
            assertEquals(VoiceState.Ready("Hallo"), flow.state)
            assertEquals(listOf(Insert("Hallo")), flow.onAction(VoiceAction.INSERT, 0))
            flow.onAction(VoiceAction.DISCARD, 0)
        }
    }

    @Test
    fun `missing audio offers only to discard`() {
        assertEquals(emptyList(), sent().onAudioMissing(7)) // anderer Auftrag
        assertEquals(listOf(Disconnect), flow.onAudioMissing(1))
        assertEquals(VoiceFailure.UNREADABLE, failed().why)
        assertEquals(listOf(VoiceAction.DISCARD), actionsOf(flow.state))
    }

    @Test
    fun `hidden keyboard gets no text, a shown one does`() {
        sent().onHidden(3_000)
        assertIs<VoiceState.Converting>(flow.state)
        flow.onResult(1, Outcome.TEXT, "Hallo", "")
        assertEquals(VoiceState.Ready("Hallo"), flow.state)
        flow.onAction(VoiceAction.DISCARD, 0)
        flow.onShown(isNewField = false)
        flow.onHold(10_000)
        answer()
        flow.onRelease(12_000)
        flow.onSaved(2, Saved.OK)
        assertEquals(listOf(Disconnect, Insert("Du")), flow.onResult(2, Outcome.TEXT, "Du", ""))
    }

    @Test
    fun `audio is deleted only after the text is in the field`() {
        assertEquals(listOf(Disconnect, Insert("Hallo")), sent().onResult(1, Outcome.TEXT, "Hallo", ""))
        assertEquals(emptyList(), flow.onInserted(false, 0))
        assertEquals(VoiceState.Ready("Hallo"), flow.state)
        flow.onAction(VoiceAction.INSERT, 0)
        assertEquals(listOf(DropRecording), flow.onInserted(true, 0))
        assertEquals(VoiceState.Inserted(5_000), flow.state)
    }

    @Test
    fun `undo for five seconds, gone after typing, new field or hiding`() {
        fun inserted() {
            flow.onHold(0)
            answer()
            flow.onRelease(1_000)
            val job: Int = assertIs<VoiceState.Converting>(flow.state).job
            flow.onSaved(job, Saved.OK)
            flow.onResult(job, Outcome.TEXT, "Hallo", "")
            flow.onInserted(true, 0)
        }
        inserted()
        flow.onTick(4_999)
        assertEquals(listOf(RemoveInserted), flow.onAction(VoiceAction.UNDO, 4_999))
        for (end in listOf({ flow.onTick(5_000) }, { flow.onTyped() }, { flow.onShown(true) }, { flow.onHidden(0) })) {
            flow.onShown(isNewField = false)
            inserted()
            end()
            assertEquals(VoiceState.Idle, flow.state)
            assertEquals(emptyList(), flow.onAction(VoiceAction.UNDO, 0))
        }
    }

    @Test
    fun `failure keeps the audio, retry uses the same prompt again`() {
        pinned()
        answer()
        flow.onPrompt("woertlich", 2_000)
        flow.onSaved(1, Saved.OK)
        assertEquals(listOf(Disconnect), flow.onResult(1, Outcome.FAILED, "", "OVHcloud: kein Netz"))
        assertEquals(VoiceState.Failed(VoiceFailure.PROVIDER, "OVHcloud: kein Netz", null, "woertlich", hasAudio = true), flow.state)
        assertEquals(listOf(Connect), flow.onAction(VoiceAction.RETRY, 9_000))
        assertEquals(listOf(Send(2, "woertlich")), answer())
    }

    @Test
    fun `deleted prompt is sent as chosen, retry after PROMPT_GONE sends raw text`() {
        // WHY geändert (Nutzer 2026-12-30): früher wurde ein gelöschter Prompt zum Standard; ohne gewählten Stil gilt jetzt Rohtext
        pinned()
        answer()
        flow.onPrompt("sauber", 2_000)
        flow.onSaved(1, Saved.OK)
        flow.onResult(1, Outcome.FAILED, "", "")
        flow.onAction(VoiceAction.RETRY, 9_000)
        assertEquals(listOf(Send(2, "sauber")), answer(listOf(VoicePrompt("neu", "Neu"))))
        flow.onResult(2, Outcome.PROMPT_GONE, "", "")
        assertEquals(null, failed().promptId)
        flow.onAction(VoiceAction.RETRY, 9_500)
        assertEquals(listOf(Send(3, null)), answer(listOf(VoicePrompt("neu", "Neu"))))
    }

    @Test
    fun `raw text can be inserted when forming failed`() {
        sent().onResult(1, Outcome.RAW_ONLY, "äh hallo", "Frist")
        assertEquals(listOf(VoiceAction.INSERT_RAW, VoiceAction.RETRY, VoiceAction.DISCARD), actionsOf(flow.state))
        assertEquals(listOf(Insert("äh hallo")), flow.onAction(VoiceAction.INSERT_RAW, 0))
        assertEquals(listOf(DropRecording), flow.onInserted(true, 0))
    }

    @Test
    fun `other outcomes keep the audio`() {
        for ((outcome, why) in mapOf(Outcome.SILENCE to VoiceFailure.SILENCE, Outcome.BUSY to VoiceFailure.BUSY)) {
            val fresh = VoiceFlow().apply { onAudioFound(true) }
            fresh.onAction(VoiceAction.SEND, 0)
            fresh.onServiceAnswer(VoiceContract.VERSION, true, prompts, "")
            assertEquals(listOf(Disconnect), fresh.onResult(1, outcome, "", ""))
            assertEquals(why, assertIs<VoiceState.Failed>(fresh.state).why)
        }
    }

    @Test
    fun `refused connection names the missing permission and keeps the audio`() {
        assertEquals(listOf(SaveRecording(1), Disconnect), holding().onPermissionMissing())
        assertEquals(VoiceFailure.PERMISSION, failed().why)
        flow.onSaved(1, Saved.OK)
        assertTrue(failed().hasAudio)
    }

    @Test
    fun `companion app missing, outdated or not set up`() {
        assertEquals(listOf(SaveRecording(1), Disconnect), holding().onServiceUnavailable())
        assertEquals(VoiceFailure.CONNECTION, failed().why)
        assertEquals(emptyList(), flow.onPermissionMissing(), "nach dem Fehler wartet nichts mehr auf die Zusatz-App")
        flow.onSaved(1, Saved.OK)
        flow.onAction(VoiceAction.RETRY, 0)
        flow.onServiceAnswer(VoiceContract.VERSION + 1, true, prompts, "")
        assertEquals(VoiceAction.GET_APP, actionsOf(flow.state).first())
        flow.onAction(VoiceAction.RETRY, 0)
        flow.onServiceAnswer(VoiceContract.VERSION, false, prompts, "")
        assertEquals(VoiceAction.OPEN_APP, actionsOf(flow.state).first())
        assertEquals(emptyList(), flow.onAction(VoiceAction.OPEN_APP, 0))
    }

    @Test
    fun `service dies while recording or converting`() {
        holding()
        answer()
        flow.onServiceLost()
        assertTrue(flow.isRecording)
        flow.onRelease(2_000)
        flow.onSaved(1, Saved.OK)
        assertEquals(listOf(Send(1, null)), answer())
        flow.onServiceLost()
        assertEquals(VoiceFailure.CONNECTION, failed().why)
    }

    @Test
    fun `no answer from the companion app ends after ten seconds, a running job does not`() {
        holding().onRelease(2_000)
        flow.onTick(11_999)
        assertIs<VoiceState.Converting>(flow.state)
        flow.onTick(12_000)
        assertEquals(VoiceFailure.CONNECTION, failed().why)
        flow.onSaved(1, Saved.OK)
        flow.onAction(VoiceAction.RETRY, 20_000)
        answer()
        flow.onTick(90_000)
        assertIs<VoiceState.Converting>(flow.state)
        assertFalse(flow.needsTick)
    }

    @Test
    fun `recording that could not start or be saved offers only discard`() {
        assertEquals(listOf(Disconnect), holding().onSaved(1, Saved.MICROPHONE))
        assertEquals(listOf(VoiceAction.DISCARD), actionsOf(flow.state))
        flow.onAction(VoiceAction.DISCARD, 0)
        flow.onHold(0)
        flow.onRelease(2_000)
        flow.onSaved(2, Saved.NO_SOUND)
        assertEquals(VoiceFailure.NO_SOUND, failed().why)
    }

    @Test
    fun `each problem of the recording keeps its own reason`() {
        for ((recording, saved) in Saved.entries.filter { it != Saved.OK }.withIndex()) {
            flow.onHold(0)
            flow.onRelease(2_000)
            flow.onSaved(recording + 1, saved)
            assertEquals(saved.failure, failed().why)
            assertEquals(listOf(VoiceAction.DISCARD), actionsOf(flow.state))
            flow.onAction(VoiceAction.DISCARD, 0)
        }
    }

    // ---------------------------------------------------------------- Abbruch nach jedem Schritt, späte Meldungen

    @Test
    fun `late reports of an old recording or job change nothing`() {
        holding().onRelease(100) // verworfen
        flow.onHold(200)
        assertEquals(emptyList(), flow.onSaved(1, Saved.MICROPHONE))
        assertIs<VoiceState.Holding>(flow.state)
        answer()
        flow.onRelease(2_000)
        flow.onSaved(2, Saved.OK)
        flow.onAction(VoiceAction.STOP, 2_100)
        assertEquals(emptyList(), flow.onResult(1, Outcome.TEXT, "alt", ""))
        assertEquals(VoiceState.Waiting, flow.state)
        flow.onAction(VoiceAction.SEND, 3_000)
        assertEquals(emptyList(), flow.onResult(1, Outcome.TEXT, "alt", ""))
        assertIs<VoiceState.Converting>(flow.state)
    }

    @Test
    fun `button of an old strip does nothing`() {
        waiting()
        for (action in VoiceAction.entries - actionsOf(VoiceState.Waiting).toSet()) assertEquals(emptyList(), flow.onAction(action, 0))
        assertEquals(emptyList(), flow.onPrompt("sauber", 0))
        assertEquals(VoiceState.Waiting, flow.state)
    }

    /** Nach jedem Schritt verschwindet die Tastatur: der Ton liegt noch, der Text ist da, oder alles ist erledigt; nie ein offener Auftrag ohne Ausweg. */
    @Test
    fun `hiding after any step loses nothing`() {
        val steps: List<(VoiceFlow) -> List<VoiceEffect>> = listOf(
            { it.onHold(0) },
            { it.onServiceAnswer(VoiceContract.VERSION, true, prompts, "") },
            { it.onMove(0f, 1f) },
            { it.onAction(VoiceAction.SEND, 5_000) },
            { it.onSaved(1, Saved.OK) },
            { it.onResult(1, Outcome.TEXT, "Hallo", "") },
            { it.onInserted(true, 6_000) },
        )
        for (count in 1..steps.size) {
            val cut = VoiceFlow().apply { onAudioFound(false); onShown(true) }
            val effects: List<VoiceEffect> = steps.take(count).flatMap { it(cut) } + cut.onHidden(5_500)
            val isFinished: Boolean = count == steps.size
            assertEquals(isFinished, DropRecording in effects, "nach Schritt $count")
            assertEquals(1, effects.count { it is SaveRecording }, "nach Schritt $count")
            if (isFinished) assertEquals(VoiceState.Idle, cut.state) else assertTrue(actionsOf(cut.state).isNotEmpty(), "nach Schritt $count")
            assertFalse(cut.isRecording)
        }
    }

    @Test
    fun `second hold while something is open does not record`() {
        sent()
        assertEquals(emptyList(), flow.onHold(99_000))
        flow.onAction(VoiceAction.STOP, 99_000)
        assertEquals(emptyList(), flow.onHold(99_000))
        assertEquals(VoiceState.Waiting, flow.state)
    }
}
