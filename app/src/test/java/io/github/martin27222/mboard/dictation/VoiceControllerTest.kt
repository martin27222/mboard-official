// WHAT: Sperren und Zusammenspiel: Passwortfeld, gesperrtes Gerät, Text für ein verlassenes Feld, Aufnahme nach Neustart, ausgeschalteter Schalter.
package io.github.martin27222.mboard.dictation

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.common.Constants
import io.github.martin27222.mboard.MBoardVoice
import io.github.martin27222.mboard.core.Saved
import io.github.martin27222.mboard.core.VoiceAction
import io.github.martin27222.mboard.core.VoiceContract
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.core.VoicePrompt
import java.io.File
import java.time.Duration
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TEXT = InputType.TYPE_CLASS_TEXT
private const val PASSWORD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [
    CompanionShadow::class, ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class, ShadowInputMethodService::class,
    ShadowKeyboardSwitcher::class, ShadowFacilitator2::class,
])
class VoiceControllerTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ime = Robolectric.setupService(LatinIME::class.java)
    private val field = ShadowInputMethodService
    private val audio = File(app.noBackupFilesDir, "voice/audio.m4a")
    private val controller = VoiceController(app, worker = Runnable::run) // ohne eigenen Thread: jeder Lauf gleich

    @BeforeTest
    fun reset() {
        field.reset()
        CompanionShadow.answer = PackageManager.SIGNATURE_MATCH
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val service = Messenger(Handler(Looper.getMainLooper()) { true }) // schweigt; Antworten gibt der Test
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(BuildConfig.MBOARD_VOICE_PACKAGE, VoiceContract.SERVICE), service.binder)
        audio.parentFile?.deleteRecursively()
        controller.attach(ime, FrameLayout(ime))
    }

    private fun open(type: Int, isNewField: Boolean = true) {
        field.currentInputType = type
        val info = EditorInfo().apply { inputType = type }
        ime.onStartInput(info, false)
        ime.onStartInputView(info, false)
        controller.onShown(isNewField)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun hold() {
        val key: Key = mock(Key::class.java)
        `when`(key.height).thenReturn(100)
        val view: MainKeyboardView = mock(MainKeyboardView::class.java)
        `when`(view.context).thenReturn(ime)
        controller.holdPanel(key, view)
    }

    /** Aufgenommen, losgelassen, Auftrag 1 läuft. */
    private fun convert() {
        hold()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        audio.writeText("Ton") // Robolectric nimmt nichts auf
        controller.onRelease()
        controller.onSaved(1, Saved.OK)
        controller.onServiceAnswer(VoiceContract.VERSION, true, listOf(VoicePrompt("a", "A")), "")
    }

    @Test
    fun `no recording in password fields, on a locked device or without the genuine companion app`() {
        open(TEXT)
        assertTrue(controller.canHold())
        CompanionShadow.answer = PackageManager.SIGNATURE_NO_MATCH
        assertFalse(controller.canHold())
        CompanionShadow.answer = PackageManager.SIGNATURE_MATCH
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(true)
        assertFalse(controller.canHold())
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(false)
        open(PASSWORD)
        assertFalse(controller.canHold())
    }

    @Test
    fun `text goes into the field it was spoken for`() {
        open(TEXT)
        convert()
        controller.onResult(1, Outcome.TEXT, "Hallo", "")
        assertEquals("Hallo", field.text)
    }

    /** WHY isNewField = false: so meldet ein Browser den Wechsel in ein anderes Feld derselben Seite. */
    @Test
    fun `text never reaches a password field, it waits for the next field`() {
        open(TEXT)
        convert()
        open(PASSWORD, isNewField = false)
        controller.onResult(1, Outcome.TEXT, "Hallo", "")
        assertEquals("", field.text)
        assertFalse(controller.isStripShown)
        open(TEXT)
        assertTrue(controller.isStripShown)
        controller.onAction(VoiceAction.INSERT)
        assertEquals("Hallo", field.text)
    }

    /** WHY ohne neue Meldung vom Feld: die Sperre greift auch, wenn das Gerät genau vor der Antwort gesperrt wird. */
    @Test
    fun `text is not inserted on a device locked meanwhile`() {
        open(TEXT)
        convert()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(true)
        controller.onResult(1, Outcome.TEXT, "Hallo", "")
        assertEquals("", field.text)
    }

    @Test
    fun `recording from before a restart is offered once the device is unlocked`() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(true)
        open(TEXT)
        assertFalse(controller.isStripShown)
        audio.parentFile?.mkdirs()
        audio.writeText("Ton") // erst nach dem Entsperren sichtbar
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(false)
        open(TEXT)
        assertTrue(controller.isStripShown)
        assertTrue(audio.exists())
    }

    @Test
    fun `enter types as usual unless a recording is pinned`() {
        open(TEXT)
        assertFalse(controller.onKeyInput(isEnter = true))
        hold()
        controller.onMove(right = 0f, up = 1f)
        assertFalse(controller.onKeyInput(isEnter = false))
        assertTrue(controller.onKeyInput(isEnter = true))
        assertFalse(controller.onKeyInput(isEnter = true)) // schon gesendet
    }

    /** Der Test-Bau hat wie debug `mboard_voice` = false (an nur in release und beta). */
    @Test
    fun `switched off nothing happens`() {
        val enter: Key = mock(Key::class.java)
        `when`(enter.code).thenReturn(Constants.CODE_ENTER)
        MBoardVoice.onInputViewCreated(ime, View(ime))
        MBoardVoice.onStartInputView(isNewField = true)
        assertFalse(MBoardVoice.takesHold(enter))
        assertFalse(MBoardVoice.onKeyInput(Constants.CODE_ENTER))
        assertFalse(MBoardVoice.isStripShown)
    }
}
