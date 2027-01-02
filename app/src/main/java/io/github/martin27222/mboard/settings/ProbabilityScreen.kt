// WHAT: Seite "Wahrscheinlichkeitsmodell": Startwerte (README_MBOARD_MODELL_STARTWERTE.md) und Umrechnung je Wörterbuch-Sprache.
// WHY: eigene Seite: viele Startwerte des Modells; die Hauptseite bleibt übersichtlich.
// WHY: Sprachen = aktive Tastatur-Sprachen + Sprachen mit Startwert: je genutztem Wörterbuch einstellbar (Vorgabe Nutzer), HU mit Rang-Skala vorbelegt.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.ListPreference
import helium314.keyboard.settings.preferences.PreferenceCategory
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.MBoardLanguageTables
import io.github.martin27222.mboard.MBoardPrefs
import io.github.martin27222.mboard.core.ConsciousMode
import io.github.martin27222.mboard.core.DictScale
import io.github.martin27222.mboard.core.DictScaleKind
import io.github.martin27222.mboard.core.LanguageDefaults
import io.github.martin27222.mboard.core.ProbabilityConfig
import io.github.martin27222.mboard.core.RateMode

@Composable
fun ProbabilityScreen(onClickBack: () -> Unit) {
    val context = LocalContext.current
    val d: ProbabilityConfig = MBoardPrefs.DEFAULTS.probability
    val refresh: () -> Unit = { MBoardBridge.refreshConfig(context) }
    val scales: Map<String, DictScale>? = MBoardLanguageTables.rememberLanguages()?.let { LanguageDefaults.scales(it) }
    val languages: List<String> = remember(scales) { scales?.let { languagesShown(it) }.orEmpty() }
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.mboard_probability_title),
        settings = emptyList(),
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).then(Modifier.padding(innerPadding))) {
                PreferenceCategory(stringResource(R.string.mboard_probability_category_decision))
                NumberPreference(stringResource(R.string.mboard_prob_correction_ratio), MBoardPrefs.PROB_CORRECTION_RATIO,
                    d.correctionRatio, 1.0..100.0, stringResource(R.string.mboard_prob_correction_ratio_summary),
                    info = stringResource(R.string.mboard_prob_correction_ratio_info), onChanged = refresh)
                WithInfo(stringResource(R.string.mboard_prob_conscious_mode_info)) {
                    ListPreference(
                        setting = Setting(context, MBoardPrefs.PROB_CONSCIOUS_MODE, R.string.mboard_prob_conscious_mode) {},
                        items = listOf(
                            stringResource(R.string.mboard_prob_conscious_fixed) to ConsciousMode.FIXED.name,
                            stringResource(R.string.mboard_prob_conscious_bayes) to ConsciousMode.BAYES.name,
                        ),
                        default = d.consciousMode.name,
                        description = stringResource(R.string.mboard_prob_conscious_mode_summary),
                        onChanged = { refresh() },
                    )
                }
                NumberPreference(stringResource(R.string.mboard_prob_conscious_factor), MBoardPrefs.PROB_CONSCIOUS_FACTOR,
                    d.consciousFactor, 0.0..1000.0, stringResource(R.string.mboard_prob_conscious_factor_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_pair_prior_errors), MBoardPrefs.PROB_PAIR_PRIOR_ERRORS,
                    d.pairPriorErrors, 0.001..100.0, stringResource(R.string.mboard_prob_pair_prior_errors_summary),
                    info = stringResource(R.string.mboard_prob_pair_prior_errors_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_alpha), MBoardPrefs.PROB_ALPHA,
                    d.alpha, 1.0..10_000_000.0, stringResource(R.string.mboard_prob_alpha_summary), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_pair_prior), MBoardPrefs.PROB_PAIR_PRIOR,
                    d.pairPrior, 0.1..1000.0, stringResource(R.string.mboard_prob_pair_prior_summary),
                    info = stringResource(R.string.mboard_prob_pair_prior_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_pair_discount), MBoardPrefs.PROB_PAIR_DISCOUNT,
                    d.pairDiscount, 0.0..1.0, stringResource(R.string.mboard_prob_pair_discount_summary),
                    info = stringResource(R.string.mboard_prob_pair_discount_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_frequency_exponent), MBoardPrefs.PROB_FREQUENCY_EXPONENT,
                    d.frequencyExponent, 0.1..3.0, stringResource(R.string.mboard_prob_frequency_exponent_summary), onChanged = refresh)
                WithInfo(stringResource(R.string.mboard_prob_new_word_mode_info)) {
                    ListPreference(
                        setting = Setting(context, MBoardPrefs.PROB_NEW_WORD_MODE, R.string.mboard_prob_new_word_mode) {},
                        items = listOf(
                            stringResource(R.string.mboard_prob_new_word_fixed) to RateMode.FIXED.name,
                            stringResource(R.string.mboard_prob_new_word_learned) to RateMode.LEARNED.name,
                        ),
                        default = d.newWordMode.name,
                        description = stringResource(R.string.mboard_prob_new_word_mode_summary),
                        onChanged = { refresh() },
                    )
                }

                PreferenceCategory(stringResource(R.string.mboard_probability_category_typos))
                NumberPreference(stringResource(R.string.mboard_prob_case_changed), MBoardPrefs.PROB_CASE_CHANGED,
                    d.caseChanged, 0.01..0.99, stringResource(R.string.mboard_prob_case_changed_summary),
                    info = stringResource(R.string.mboard_prob_case_changed_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_accent_forgotten), MBoardPrefs.PROB_ACCENT_FORGOTTEN,
                    d.accentForgotten, 0.0001..0.5, stringResource(R.string.mboard_prob_accent_forgotten_summary),
                    info = stringResource(R.string.mboard_prob_accent_forgotten_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_accent_forgotten_hard), MBoardPrefs.PROB_ACCENT_FORGOTTEN_HARD,
                    d.accentForgottenHard, 0.0001..0.5, stringResource(R.string.mboard_prob_accent_forgotten_hard_summary),
                    info = stringResource(R.string.mboard_prob_accent_forgotten_hard_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_space_missing), MBoardPrefs.PROB_SPACE_MISSING,
                    d.spaceMissing, 0.00001..0.5, stringResource(R.string.mboard_prob_space_missing_summary),
                    info = stringResource(R.string.mboard_prob_space_missing_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_key_variant_min), MBoardPrefs.PROB_KEY_VARIANT_MIN,
                    d.keyVariantMinFactor, 0.00001..0.5, stringResource(R.string.mboard_prob_key_variant_min_summary),
                    info = stringResource(R.string.mboard_prob_key_variant_min_info), onChanged = refresh)
                WithInfo(stringResource(R.string.mboard_prob_compound_max_parts_info)) {
                    ListPreference(
                        setting = Setting(context, MBoardPrefs.PROB_COMPOUND_MAX_PARTS, R.string.mboard_prob_compound_max_parts) {},
                        items = listOf(
                            stringResource(R.string.mboard_prob_compound_off) to "1",
                            stringResource(R.string.mboard_prob_compound_two) to "2",
                            stringResource(R.string.mboard_prob_compound_three) to "3",
                        ),
                        default = d.compoundMaxParts.toString(),
                        description = stringResource(R.string.mboard_prob_compound_max_parts_summary),
                        onChanged = { refresh() },
                    )
                }
                NumberPreference(stringResource(R.string.mboard_prob_follow_up), MBoardPrefs.PROB_FOLLOW_UP,
                    d.followUpFactor, 1.0..100.0, stringResource(R.string.mboard_prob_follow_up_summary),
                    info = stringResource(R.string.mboard_prob_follow_up_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_prior_errors), MBoardPrefs.PROB_PRIOR_ERRORS,
                    d.priorErrors, 0.001..100.0, stringResource(R.string.mboard_prob_prior_errors_summary),
                    info = stringResource(R.string.mboard_prob_prior_errors_info), onChanged = refresh)
                NumberPreference(stringResource(R.string.mboard_prob_learned_rate_floor), MBoardPrefs.PROB_LEARNED_RATE_FLOOR,
                    d.learnedRateFloor, 0.0..1.0, stringResource(R.string.mboard_prob_learned_rate_floor_summary),
                    info = stringResource(R.string.mboard_prob_learned_rate_floor_info), onChanged = refresh)

                // WHY erst nach dem Laden: die Startwerte je Sprache stehen in den Sprachdateien
                scales?.let { defaults -> languages.forEach { language -> DictionaryScalePreferences(language, defaults, refresh) } }
            }
        }
    }
}

/** Aktive Sprachen und alle mit Sprachdatei ([defaults]), sortiert. */
private fun languagesShown(defaults: Map<String, DictScale>): List<String> =
    (SubtypeSettings.getEnabledSubtypes().map { it.locale().language } + defaults.keys).filter { it.isNotEmpty() }.distinct().sorted()

/** Umrechnung f -> Anteil für [language]: Art (Log/Rang) und ihre Zahlen.  Startwerte aus [defaults] über [DictScale.templateOf]. */
@Composable
private fun DictionaryScalePreferences(language: String, defaults: Map<String, DictScale>, refresh: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val scale: DictScale = remember(version) { MBoardPrefs.dictionaryScale(context.prefs(), language, defaults) }
    PreferenceCategory(stringResource(R.string.mboard_dict_scale_category, language))
    WithInfo(stringResource(R.string.mboard_dict_scale_kind_info)) {
        ListPreference(
            setting = Setting(context, MBoardPrefs.dictKindKey(language), R.string.mboard_dict_scale_kind) {},
            items = listOf(
                stringResource(R.string.mboard_dict_scale_log) to DictScaleKind.LOG.name,
                stringResource(R.string.mboard_dict_scale_rank) to DictScaleKind.RANK.name,
            ),
            default = DictScale.defaultOf(language, defaults).kind.name,
            description = stringResource(R.string.mboard_dict_scale_kind_summary),
            onChanged = {
                refresh()
                version++
            },
        )
    }
    when (scale) {
        is DictScale.Log -> {
            NumberPreference(stringResource(R.string.mboard_dict_anchor_share), MBoardPrefs.dictAnchorShareKey(language),
                scale.anchorShare, 0.001..0.5, stringResource(R.string.mboard_dict_anchor_share_summary, scale.anchors.joinToString()),
                    info = stringResource(R.string.mboard_dict_anchor_share_info), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_step), MBoardPrefs.dictStepKey(language),
                scale.step, 1.01..1.5, stringResource(R.string.mboard_dict_step_summary),
                    info = stringResource(R.string.mboard_dict_step_info), onChanged = refresh)
        }
        is DictScale.Rank -> {
            NumberPreference(stringResource(R.string.mboard_dict_anchor_rank), MBoardPrefs.dictAnchorRankKey(language),
                scale.anchorRank, 1.0..100_000.0, stringResource(R.string.mboard_dict_anchor_rank_summary, scale.anchors.joinToString()), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_ranks_per_step), MBoardPrefs.dictRanksPerStepKey(language),
                scale.ranksPerStep, 1.0..100_000.0, stringResource(R.string.mboard_dict_ranks_per_step_summary), onChanged = refresh)
            NumberPreference(stringResource(R.string.mboard_dict_zipf_sum), MBoardPrefs.dictZipfSumKey(language),
                scale.zipfSum, 1.0..100.0, stringResource(R.string.mboard_dict_zipf_sum_summary), onChanged = refresh)
        }
    }
}
