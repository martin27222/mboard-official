// WHAT: Gemeinsame Bausteine der eigenen Einstellungs-Seiten: geladener Kern, Zahlenformat, Zahlen-Einstellung, Schalter mit Erklärung, aufklappbare Feinheiten.
// WHY: Zahl als Text-Eingabe statt Schieberegler: exakte Werte wie 1,5 (Regler liefert 1,4999 …).
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.SwitchPreference
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.MBoardCore
import java.text.DecimalFormat

/** Kern der Bewertungsschicht; null, solange die Datenbank lädt.  Stößt das Laden an, falls die Tastatur noch nicht lief. */
@Composable
fun rememberLoadedCore(): MBoardCore? {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MBoardBridge.ensureLoaded(context) }
    val core: MBoardCore? by MBoardBridge.core.collectAsState()
    return core
}

/** Höchstens 2 Nachkommastellen, Dezimalzeichen der Systemsprache. */
fun formatNumber(value: Double): String = DecimalFormat("0.##").format(value)

/** Zahl-Einstellung mit Text-Eingabe.  Speichert als Text unter [key]; [onChanged] nach jeder Änderung. */
@Composable
fun NumberPreference(
    name: String,
    key: String,
    default: Double,
    range: ClosedFloatingPointRange<Double>,
    description: String? = null,
    info: String? = null,
    onChanged: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var value by remember { mutableStateOf(MBoardPrefs.number(prefs, key, default)) }
    WithInfo(info) {
        Preference(name = name, onClick = { showDialog = true }, description = description) {
            Text(formatNumber(value))
        }
    }
    if (showDialog) {
        TextInputDialog(
            onDismissRequest = { showDialog = false },
            onConfirmed = { text ->
                val parsed: Double = MBoardPrefs.parseNumber(text) ?: return@TextInputDialog
                prefs.edit { putString(key, parsed.toString()) }
                value = parsed
                onChanged()
            },
            title = { Text(name) },
            description = { Text(stringResource(R.string.mboard_number_range, formatNumber(range.start), formatNumber(range.endInclusive))) },
            initialText = formatNumber(value),
            keyboardType = KeyboardType.Decimal,
            checkTextValid = { text -> MBoardPrefs.parseNumber(text)?.let { it in range } == true },
            neutralButtonText = stringResource(R.string.button_default),
            onNeutral = {
                prefs.edit { remove(key) }
                value = default
                onChanged()
            },
        )
    }
}

/** Eine Zahl-Einstellung als Daten, damit [FineTuning] sie anzeigen und mit dem Standard vergleichen kann (eine Quelle für Schlüssel + Standard). */
data class NumberSetting(
    val nameId: Int,
    val key: String,
    val default: Double,
    val range: ClosedFloatingPointRange<Double>,
    val summaryId: Int,
    /** Lange Erklärung hinter ⓘ; null = Kurzsatz genügt. */
    val infoId: Int? = null,
)

/**
 * [content] mit ⓘ rechts daneben, falls [info] gesetzt: Tippen öffnet [info] als Dialog.
 * WHY ⓘ statt Text darunter: lange Erklärung nimmt sonst dauerhaft Platz (UX_SOFT X2; Vorgabe Nutzer 2026-12-31: sichtbar ein kurzer Satz).
 * WHY rechts daneben: die Zeilen des Originals haben keinen Platz neben der Beschriftung.
 */
@Composable
fun WithInfo(info: String?, content: @Composable () -> Unit) {
    if (info == null) return content()
    var showInfo: Boolean by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { content() }
        IconButton(onClick = { showInfo = true }) {
            Text(text = "ⓘ", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (showInfo) InfoDialog(info) { showInfo = false }
}

/** Schalter mit kurzem Satz darunter und langer Erklärung [info] hinter ⓘ ([WithInfo]). */
@Composable
fun InfoSwitchPreference(name: String, key: String, default: Boolean, description: String, info: String, onCheckedChange: (Boolean) -> Unit = {}) {
    WithInfo(info) {
        SwitchPreference(name = name, key = key, default = default, description = description, onCheckedChange = onCheckedChange)
    }
}

/**
 * Aufklappbare Gruppe „Feinheiten“ mit den Zahlen eines Blocks; zu Beginn zu, Zeile darunter: wie viele vom Standard abweichen.
 * WHY: Zahlen ändert man selten, sie machten die Seite lang (UX_FORMS.md „Settings“: Seltenes zuklappen, mit Stand in einer Zeile).
 * WHY rememberSaveable statt Einstellung: bleibt offen beim Wechsel auf eine Unterseite und zurück; nach Neustart wieder zu = ruhige Seite,
 *     und kein zusätzlicher Schlüssel im Einstellungs-Export.
 */
@Composable
fun FineTuning(numbers: List<NumberSetting>, onChanged: () -> Unit) {
    val prefs = LocalContext.current.prefs()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    // WHY version gelesen: nach jeder Änderung neu zählen (SharedPreferences meldet sich in Compose nicht von selbst)
    val changed: Int = version.let { numbers.count { MBoardPrefs.number(prefs, it.key, it.default) != it.default } }
    Preference(
        name = stringResource(R.string.mboard_fine_tuning),
        description = if (changed == 0) stringResource(R.string.mboard_fine_tuning_default)
            else stringResource(R.string.mboard_fine_tuning_changed, changed),
        onClick = { expanded = !expanded },
    ) {
        // WHY Pfeil des Originals gedreht: keine Icon-Bibliothek eingebunden; ↓ = aufklappen, ↑ = zuklappen
        Icon(painterResource(R.drawable.ic_arrow_left), null, Modifier.rotate(if (expanded) 90f else -90f))
    }
    if (expanded) {
        numbers.forEach { n ->
            NumberPreference(stringResource(n.nameId), n.key, n.default, n.range, stringResource(n.summaryId), n.infoId?.let { stringResource(it) }) {
                version++
                onChanged()
            }
        }
    }
}
