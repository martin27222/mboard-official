// WHAT: Hauptseite der eigenen Einstellungen in Blöcken: Allgemein, beim Tippen (Tastenwahl, Finger-Versatz), Autokorrektur, Diagnose; Zahlen je Block zugeklappt.
// WHY: jede Änderung ruft refreshConfig: der Kern liest Einstellungen nur dort (eine Quelle), Wirkung sofort.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.SwitchPreference
import helium314.keyboard.settings.preferences.backupLauncher
import io.github.martin27222.mboard.MBoardBackup
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.BackupScope
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.KeyChoiceOutcome
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.RevertTrail
import io.github.martin27222.mboard.core.Stats
import kotlin.math.roundToInt

@Composable
fun MBoardScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val core: MBoardCore? = rememberLoadedCore()
    val defaults = MBoardPrefs.DEFAULTS
    val refresh: () -> Unit = { MBoardBridge.refreshConfig(context) }
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.mboard_title),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                // WHY diese Reihenfolge (Vorgabe Nutzer: logische Blöcke): Weg eines Worts – Taste beim Tippen, dann Korrektur am
                //     Wortende; je Block sichtbar nur Schalter und Daten-Seiten, Zahlen zugeklappt unter „Feinheiten“ am Blockende
                //     (Vorgabe Nutzer 2026-12-23: weniger Clutter); alles nur zum Prüfen im Block „Diagnose“ zuletzt.
                BlockHeading(stringResource(R.string.mboard_block_general), stringResource(R.string.mboard_block_general_hint))
                Preference(
                    name = stringResource(R.string.mboard_probability_title),
                    description = stringResource(R.string.mboard_probability_entry_summary),
                    onClick = { SettingsDestination.navigateTo(MBoardDestination.Probability) },
                ) { NextScreenIcon() }
                DataLink(R.string.mboard_app_rules, core?.appRules?.snapshot()?.size, MBoardDestination.AppRules)

                BlockHeading(stringResource(R.string.mboard_block_typing), stringResource(R.string.mboard_block_typing_hint))
                PreferenceCategory(stringResource(R.string.mboard_sub_key_choice))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_key_choice_enabled),
                    key = MBoardPrefs.KEY_CHOICE_ENABLED,
                    default = defaults.keyChoiceEnabled,
                    description = stringResource(R.string.mboard_key_choice_enabled_summary),
                    info = stringResource(R.string.mboard_key_choice_enabled_info),
                    onCheckedChange = { refresh() },
                )
                PreferenceCategory(stringResource(R.string.mboard_sub_finger))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_finger_enabled),
                    key = MBoardPrefs.FINGER_ENABLED,
                    default = defaults.fingerOffsetEnabled,
                    description = stringResource(R.string.mboard_finger_enabled_summary),
                    info = stringResource(R.string.mboard_finger_enabled_info),
                    onCheckedChange = { refresh() },
                )
                Preference(
                    name = stringResource(R.string.mboard_fingers),
                    description = if (core == null) stringResource(R.string.mboard_loading) else stringResource(
                        R.string.mboard_fingers_summary,
                        core.fingers.taps(Posture.PORTRAIT).roundToInt(),
                        core.fingers.taps(Posture.LANDSCAPE).roundToInt(),
                    ),
                    onClick = { SettingsDestination.navigateTo(MBoardDestination.Fingers) },
                ) { NextScreenIcon() }
                FineTuning(typingNumbers(defaults), refresh)

                BlockHeading(stringResource(R.string.mboard_block_correction), stringResource(R.string.mboard_block_correction_hint))
                PreferenceCategory(stringResource(R.string.mboard_sub_shortcuts))
                SwitchPreference(
                    name = stringResource(R.string.mboard_shortcuts_enabled),
                    key = MBoardPrefs.SHORTCUTS_ENABLED,
                    default = defaults.shortcutsEnabled,
                    description = stringResource(R.string.mboard_shortcuts_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                DataLink(R.string.mboard_shortcuts, core?.shortcuts?.snapshot()?.size, MBoardDestination.Shortcuts)

                PreferenceCategory(stringResource(R.string.mboard_sub_learning))
                SwitchPreference(
                    name = stringResource(R.string.mboard_learning_enabled),
                    key = MBoardPrefs.LEARNING_ENABLED,
                    default = defaults.learningEnabled,
                    description = stringResource(R.string.mboard_learning_enabled_summary),
                    onCheckedChange = { refresh() },
                )
                DataLink(R.string.mboard_words, core?.words?.size, MBoardDestination.Words)
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_learn_sentence_start),
                    key = MBoardPrefs.LEARN_SENTENCE_START,
                    default = defaults.learnSentenceStart,
                    description = stringResource(R.string.mboard_learn_sentence_start_summary),
                    info = stringResource(R.string.mboard_learn_sentence_start_info),
                    onCheckedChange = { refresh() },
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_applying))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_scoring_enabled),
                    key = MBoardPrefs.SCORING_ENABLED,
                    default = defaults.scoringEnabled,
                    description = stringResource(R.string.mboard_scoring_enabled_summary),
                    info = stringResource(R.string.mboard_scoring_enabled_info),
                    onCheckedChange = { refresh() },
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_language))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_language_enabled),
                    key = MBoardPrefs.LANGUAGE_ENABLED,
                    default = defaults.languageEnabled,
                    description = stringResource(R.string.mboard_language_enabled_summary),
                    info = stringResource(R.string.mboard_language_enabled_info),
                    onCheckedChange = { refresh() },
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_pairs))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_pairs_enabled),
                    key = MBoardPrefs.PAIRS_ENABLED,
                    default = defaults.pairsEnabled,
                    description = stringResource(R.string.mboard_pairs_enabled_summary),
                    info = stringResource(R.string.mboard_pairs_enabled_info),
                    onCheckedChange = { refresh() },
                )
                Preference(
                    name = stringResource(R.string.mboard_pairs),
                    description = if (core == null) stringResource(R.string.mboard_loading)
                        else stringResource(R.string.mboard_pairs_summary, core.pairs.size),
                    onClick = {},
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_typos))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_typos_enabled),
                    key = MBoardPrefs.TYPOS_ENABLED,
                    default = defaults.typosEnabled,
                    description = stringResource(R.string.mboard_typos_enabled_summary),
                    info = stringResource(R.string.mboard_typos_enabled_info),
                    onCheckedChange = { refresh() },
                )
                Preference(
                    name = stringResource(R.string.mboard_typos),
                    description = if (core == null) stringResource(R.string.mboard_loading)
                        else stringResource(R.string.mboard_typos_info_summary, core.typos.size),
                    onClick = {},
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_touch))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_touch_enabled),
                    key = MBoardPrefs.TOUCH_ENABLED,
                    default = defaults.touchEnabled,
                    description = stringResource(R.string.mboard_touch_enabled_summary),
                    info = stringResource(R.string.mboard_touch_enabled_info),
                    onCheckedChange = { refresh() },
                )

                PreferenceCategory(stringResource(R.string.mboard_sub_text))
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_capitalize_sentence_start),
                    key = MBoardPrefs.CAPITALIZE_SENTENCE_START,
                    default = defaults.capitalizeSentenceStart,
                    description = stringResource(R.string.mboard_capitalize_sentence_start_summary),
                    info = stringResource(R.string.mboard_capitalize_sentence_start_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_join_words_enabled),
                    key = MBoardPrefs.JOIN_WORDS_ENABLED,
                    default = defaults.joinWordsEnabled,
                    description = stringResource(R.string.mboard_join_words_enabled_summary),
                    info = stringResource(R.string.mboard_join_words_enabled_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_phase_enabled),
                    key = MBoardPrefs.PHASE_ENABLED,
                    default = defaults.phaseEnabled,
                    description = stringResource(R.string.mboard_phase_enabled_summary),
                    info = stringResource(R.string.mboard_phase_enabled_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_spread_phase_enabled),
                    key = MBoardPrefs.SPREAD_PHASE_ENABLED,
                    default = defaults.spreadPhaseEnabled,
                    description = stringResource(R.string.mboard_spread_phase_enabled_summary),
                    info = stringResource(R.string.mboard_spread_phase_enabled_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_decide_while_typing),
                    key = MBoardPrefs.DECIDE_WHILE_TYPING,
                    default = defaults.decideWhileTyping,
                    description = stringResource(R.string.mboard_decide_while_typing_summary),
                    info = stringResource(R.string.mboard_decide_while_typing_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_correct_resumed_words),
                    key = MBoardPrefs.CORRECT_RESUMED_WORDS,
                    default = defaults.correctResumedWords,
                    description = stringResource(R.string.mboard_correct_resumed_words_summary),
                    info = stringResource(R.string.mboard_correct_resumed_words_info),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_revert_older_enabled),
                    key = MBoardPrefs.REVERT_OLDER_ENABLED,
                    default = defaults.revertOlderEnabled,
                    description = stringResource(R.string.mboard_revert_older_enabled_summary),
                    info = stringResource(R.string.mboard_revert_older_enabled_info),
                    onCheckedChange = { refresh() },
                )
                FineTuning(correctionNumbers(defaults), refresh)

                BlockHeading(stringResource(R.string.mboard_block_diagnose), stringResource(R.string.mboard_block_diagnose_hint))
                StatsPreference(core)
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_decision_log_enabled),
                    key = MBoardPrefs.DECISION_LOG_ENABLED,
                    default = defaults.decisionLogEnabled,
                    description = stringResource(R.string.mboard_decision_log_enabled_summary),
                    info = stringResource(R.string.mboard_decision_log_enabled_info),
                    onCheckedChange = { refresh() },
                )
                DataLink(R.string.mboard_decision_log, core?.decisionLog?.snapshot()?.size, MBoardDestination.DecisionLog)
                SwitchPreference(
                    name = stringResource(R.string.mboard_decision_log_shift),
                    key = MBoardPrefs.DECISION_LOG_SHIFT,
                    default = MBoardPrefs.DECISION_LOG_SHIFT_DEFAULT,
                    description = stringResource(R.string.mboard_decision_log_shift_summary),
                    onCheckedChange = { refresh() },
                )
                InfoSwitchPreference(
                    name = stringResource(R.string.mboard_finger_verbose),
                    key = MBoardPrefs.FINGER_VERBOSE,
                    default = MBoardPrefs.FINGER_VERBOSE_DEFAULT,
                    description = stringResource(R.string.mboard_finger_verbose_summary),
                    info = stringResource(R.string.mboard_finger_verbose_info),
                )
                SettingsExportPreference()
                FineTuning(diagnoseNumbers(defaults), refresh)
            }
        }
    }
}

/** Zahlen des Blocks „Beim Tippen“, Reihenfolge wie die Schalter darüber. */
private fun typingNumbers(d: CoreConfig): List<NumberSetting> = listOf(
    NumberSetting(R.string.mboard_key_choice_core, MBoardPrefs.KEY_CHOICE_CORE, d.keyChoiceCore,
        0.0..CoreConfig.MAX_KEY_CHOICE_CORE, R.string.mboard_key_choice_core_summary, R.string.mboard_key_choice_core_info),
    NumberSetting(R.string.mboard_finger_half_taps, MBoardPrefs.FINGER_HALF_TAPS, d.fingerHalfTaps,
        0.0..CoreConfig.MAX_FINGER_HALF_TAPS, R.string.mboard_finger_half_taps_summary, R.string.mboard_finger_half_taps_info),
    NumberSetting(R.string.mboard_finger_radius, MBoardPrefs.FINGER_RADIUS, d.fingerNeighbourRadius,
        0.0..CoreConfig.MAX_FINGER_RADIUS, R.string.mboard_finger_radius_summary, R.string.mboard_finger_radius_info),
    NumberSetting(R.string.mboard_finger_max_shift, MBoardPrefs.FINGER_MAX_SHIFT, d.fingerMaxShift,
        0.0..CoreConfig.MAX_FINGER_SHIFT, R.string.mboard_finger_max_shift_summary, R.string.mboard_finger_max_shift_info),
    NumberSetting(R.string.mboard_finger_max_taps, MBoardPrefs.FINGER_MAX_TAPS, d.fingerMaxTapsPerKey,
        CoreConfig.MIN_FINGER_TAPS_PER_KEY..100_000.0, R.string.mboard_finger_max_taps_summary, R.string.mboard_finger_max_taps_info),
)

/** Zahlen des Blocks „Autokorrektur“, Reihenfolge wie die Unterüberschriften darüber. */
private fun correctionNumbers(d: CoreConfig): List<NumberSetting> = listOf(
    NumberSetting(R.string.mboard_points_typed, MBoardPrefs.POINTS_TYPED, d.pointsTyped, 0.0..10.0, R.string.mboard_points_typed_summary),
    NumberSetting(R.string.mboard_points_reverted, MBoardPrefs.POINTS_REVERTED, d.pointsReverted, 0.0..10.0, R.string.mboard_points_reverted_summary),
    NumberSetting(R.string.mboard_points_picked, MBoardPrefs.POINTS_PICKED, d.pointsPicked, 0.0..10.0, R.string.mboard_points_picked_summary),
    NumberSetting(R.string.mboard_half_life_days, MBoardPrefs.HALF_LIFE_DAYS, d.halfLifeDays, 1.0..3650.0, R.string.mboard_half_life_days_summary),
    NumberSetting(R.string.mboard_delete_threshold, MBoardPrefs.DELETE_THRESHOLD, d.deleteThreshold, 0.0..1.0, R.string.mboard_delete_threshold_summary),
    NumberSetting(R.string.mboard_unlearn_reach_words, MBoardPrefs.UNLEARN_REACH_WORDS, d.unlearnReachWords.toDouble(),
        1.0..CoreConfig.MAX_UNLEARN_REACH_WORDS.toDouble(), R.string.mboard_unlearn_reach_words_summary, R.string.mboard_unlearn_reach_words_info),
    NumberSetting(R.string.mboard_candidate_min_score, MBoardPrefs.CANDIDATE_MIN_SCORE, d.candidateMinScore,
        0.1..100.0, R.string.mboard_candidate_min_score_summary, R.string.mboard_candidate_min_score_info),
    NumberSetting(R.string.mboard_language_stay, MBoardPrefs.LANGUAGE_STAY, d.languageStay, 0.5..0.999, R.string.mboard_language_stay_summary, R.string.mboard_language_stay_info),
    NumberSetting(R.string.mboard_original_suggestions_considered, MBoardPrefs.ORIGINAL_SUGGESTIONS_CONSIDERED,
        d.originalSuggestionsConsidered.toDouble(), 1.0..CoreConfig.MAX_ORIGINAL_SUGGESTIONS.toDouble(),
        R.string.mboard_original_suggestions_considered_summary, R.string.mboard_original_suggestions_considered_info),
    NumberSetting(R.string.mboard_max_pairs, MBoardPrefs.MAX_PAIRS, d.maxPairs.toDouble(), 0.0..200_000.0, R.string.mboard_max_pairs_summary),
    NumberSetting(R.string.mboard_letters_per_typo, MBoardPrefs.LETTERS_PER_TYPO, d.lettersPerTypo.toDouble(),
        CoreConfig.MIN_LETTERS_PER_TYPO.toDouble()..CoreConfig.MAX_LETTERS_PER_TYPO.toDouble(), R.string.mboard_letters_per_typo_summary, R.string.mboard_letters_per_typo_info),
    NumberSetting(R.string.mboard_revert_older_words, MBoardPrefs.REVERT_OLDER_WORDS, d.revertOlderWords.toDouble(),
        1.0..RevertTrail.LIMIT.toDouble(), R.string.mboard_revert_older_words_summary, R.string.mboard_revert_older_words_info),
)

/** Zahlen des Blocks „Diagnose“. */
private fun diagnoseNumbers(d: CoreConfig): List<NumberSetting> = listOf(
    NumberSetting(R.string.mboard_decision_log_words, MBoardPrefs.DECISION_LOG_WORDS, d.decisionLogWords.toDouble(),
        1.0..CoreConfig.MAX_DECISION_LOG_WORDS.toDouble(), R.string.mboard_decision_log_words_summary, R.string.mboard_decision_log_words_info),
)

/**
 * Überschrift eines Blocks (über den Unterüberschriften des Originals, [PreferenceCategory]) mit einem Satz, was der Block tut.
 * WHY eigene: das Original kennt nur eine Überschriften-Ebene; Blöcke müssen sich davon abheben.
 */
@Composable
private fun BlockHeading(title: String, hint: String) {
    Column(Modifier.padding(top = 16.dp)) {
        HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.primary)
        Text(
            text = title,
            modifier = Modifier.padding(top = 12.dp, start = 16.dp, end = 16.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = hint,
            modifier = Modifier.padding(top = 4.dp, start = 16.dp, end = 16.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Zeile zu einer Daten-Seite mit Anzahl der Einträge ([count] null = lädt noch). */
@Composable
private fun DataLink(titleId: Int, count: Int?, destination: String) {
    Preference(
        name = stringResource(titleId),
        description = if (count == null) stringResource(R.string.mboard_loading) else stringResource(R.string.mboard_count, count),
        onClick = { SettingsDestination.navigateTo(destination) },
    ) { NextScreenIcon() }
}

/**
 * Export nur der Einstellungen, ohne gelernte Daten und private Schlüssel ([BackupScope.SETTINGS]); gleicher Weg wie die Sicherung des Originals.
 * WHY hier statt im Sicherungs-Dialog des Originals: der hat schon drei Knöpfe; Änderung dort = Konflikt bei Upstream-Updates.
 */
@Composable
private fun SettingsExportPreference() {
    val ctx = LocalContext.current
    var error: String? by remember { mutableStateOf(null) }
    val launcher = backupLauncher(BackupScope.SETTINGS) { error = it }
    WithInfo(stringResource(R.string.mboard_settings_export_info)) {
        Preference(
            name = stringResource(R.string.mboard_settings_export),
            description = stringResource(R.string.mboard_settings_export_summary),
            onClick = { launcher.launch(MBoardBackup.backupIntent(ctx, BackupScope.SETTINGS)) },
        )
    }
    error?.let { message ->
        // WHY drop(1): backupLauncher stellt "b" (Sicherung) vor die Meldung
        InfoDialog(stringResource(R.string.backup_error, message.drop(1))) { error = null }
    }
}

/** Maß aus README_MBOARD_FAHRPLAN.md: Anteil zurückgenommener Autokorrekturen.  Antippen setzt die Zähler zurück. */
@Composable
private fun StatsPreference(core: MBoardCore?) {
    var showReset by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val corrected: Long = remember(core, version) { core?.stats?.get(Stats.AUTO_CORRECTED) ?: 0L }
    val reverted: Long = remember(core, version) { core?.stats?.get(Stats.REVERTED) ?: 0L }
    val percent: Double = if (corrected == 0L) 0.0 else 100.0 * reverted / corrected
    val keyChanged: Long = remember(core, version) { core?.stats?.get(KeyChoiceOutcome.CHANGED) ?: 0L }
    val keyKept: Long = remember(core, version) { core?.stats?.get(KeyChoiceOutcome.KEPT) ?: 0L }
    val keyUndone: Long = remember(core, version) { core?.stats?.get(KeyChoiceOutcome.UNDONE) ?: 0L }
    Preference(
        name = stringResource(R.string.mboard_stats_title),
        description = stringResource(R.string.mboard_stats_summary, corrected, reverted, formatNumber(percent)) + "\n" +
            stringResource(R.string.mboard_key_choice_stats, keyChanged, keyKept, keyUndone),
        onClick = { showReset = true },
    )
    if (showReset) {
        ConfirmationDialog(
            onDismissRequest = { showReset = false },
            onConfirmed = {
                core?.stats?.reset()
                version++
            },
            content = { Text(stringResource(R.string.mboard_stats_reset)) },
        )
    }
}
