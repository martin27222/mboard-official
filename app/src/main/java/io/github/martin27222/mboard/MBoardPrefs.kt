// WHAT: Einstellungs-Schlüssel der Bewertungsschicht und Umwandlung in CoreConfig.
// WHY: eigene Datei statt Settings/Defaults des Originals: keine Änderung an Originaldateien; Defaults stehen nur in CoreConfig.
package io.github.martin27222.mboard

import android.content.SharedPreferences
import helium314.keyboard.latin.utils.Log
import io.github.martin27222.mboard.core.ConsciousMode
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.DictScale
import io.github.martin27222.mboard.core.DictScaleKind
import io.github.martin27222.mboard.core.LanguageDefaults
import io.github.martin27222.mboard.core.ProbabilityConfig
import io.github.martin27222.mboard.core.RateMode
import kotlin.math.roundToInt

object MBoardPrefs {
    private const val TAG: String = "MBoardPrefs"
    const val SHORTCUTS_ENABLED: String = "mboard_shortcuts_enabled"
    const val LEARNING_ENABLED: String = "mboard_learning_enabled"
    const val SCORING_ENABLED: String = "mboard_scoring_enabled"
    const val CAPITALIZE_SENTENCE_START: String = "mboard_capitalize_sentence_start"
    const val JOIN_WORDS_ENABLED: String = "mboard_join_words_enabled"
    const val PHASE_ENABLED: String = "mboard_phase_enabled"
    const val SPREAD_PHASE_ENABLED: String = "mboard_spread_phase_enabled"
    const val DECIDE_WHILE_TYPING: String = "mboard_decide_while_typing"
    const val CORRECT_RESUMED_WORDS: String = "mboard_correct_resumed_words"
    const val LEARN_SENTENCE_START: String = "mboard_learn_sentence_start"
    const val UNLEARN_REACH_WORDS: String = "mboard_unlearn_reach_words"
    const val REVERT_OLDER_ENABLED: String = "mboard_revert_older_enabled"
    const val REVERT_OLDER_WORDS: String = "mboard_revert_older_words"
    const val POINTS_TYPED: String = "mboard_points_typed"
    const val POINTS_REVERTED: String = "mboard_points_reverted"
    const val POINTS_PICKED: String = "mboard_points_picked"
    const val HALF_LIFE_DAYS: String = "mboard_half_life_days"
    const val CANDIDATE_MIN_SCORE: String = "mboard_candidate_min_score"
    const val DELETE_THRESHOLD: String = "mboard_delete_threshold"
    const val DECISION_LOG_ENABLED: String = "mboard_decision_log_enabled"
    const val DECISION_LOG_WORDS: String = "mboard_decision_log_words"
    const val ORIGINAL_SUGGESTIONS_CONSIDERED: String = "mboard_original_suggestions_considered"
    const val LANGUAGE_ENABLED: String = "mboard_language_enabled"
    const val LANGUAGE_STAY: String = "mboard_language_stay"
    const val TYPOS_ENABLED: String = "mboard_typos_enabled"
    const val LETTERS_PER_TYPO: String = "mboard_letters_per_typo"
    const val TOUCH_ENABLED: String = "mboard_touch_enabled"
    const val FINGER_ENABLED: String = "mboard_finger_enabled"
    const val FINGER_HALF_TAPS: String = "mboard_finger_half_taps"
    const val FINGER_MAX_SHIFT: String = "mboard_finger_max_shift"
    const val FINGER_RADIUS: String = "mboard_finger_radius"
    const val FINGER_MAX_TAPS: String = "mboard_finger_max_taps"
    const val FINGER_VERBOSE: String = "mboard_finger_verbose"

    /** WHY hier statt CoreConfig: reine Anzeige-Einstellung der Versatz-Seite, der Kern kennt sie nicht. */
    const val FINGER_VERBOSE_DEFAULT: Boolean = false
    const val DECISION_LOG_SHIFT: String = "mboard_decision_log_shift"

    /** WHY hier statt CoreConfig: Tastenkürzel der Android-Seite ([MBoardShiftHold]), der Kern kennt es nicht. */
    const val DECISION_LOG_SHIFT_DEFAULT: Boolean = true
    const val KEY_CHOICE_ENABLED: String = "mboard_key_choice_enabled"
    const val KEY_CHOICE_CORE: String = "mboard_key_choice_core"
    const val PAIRS_ENABLED: String = "mboard_pairs_enabled"
    const val MAX_PAIRS: String = "mboard_max_pairs"
    const val PROB_CORRECTION_RATIO: String = "mboard_prob_correction_ratio"
    const val PROB_CONSCIOUS_FACTOR: String = "mboard_prob_conscious_factor"
    const val PROB_PAIR_PRIOR_ERRORS: String = "mboard_prob_pair_prior_errors"
    const val PROB_FOLLOW_UP: String = "mboard_prob_follow_up"
    const val PROB_CASE_CHANGED: String = "mboard_prob_case_changed"
    const val PROB_ACCENT_FORGOTTEN: String = "mboard_prob_accent_forgotten"
    const val PROB_ACCENT_FORGOTTEN_HARD: String = "mboard_prob_accent_forgotten_hard"
    const val PROB_SPACE_MISSING: String = "mboard_prob_space_missing"
    const val PROB_COMPOUND_MAX_PARTS: String = "mboard_prob_compound_max_parts"
    const val PROB_KEY_VARIANT_MIN: String = "mboard_prob_key_variant_min"
    const val PROB_ALPHA: String = "mboard_prob_alpha"
    const val PROB_PAIR_PRIOR: String = "mboard_prob_pair_prior"
    const val PROB_PAIR_DISCOUNT: String = "mboard_prob_pair_discount"
    const val PROB_PRIOR_ERRORS: String = "mboard_prob_prior_errors"
    const val PROB_LEARNED_RATE_FLOOR: String = "mboard_prob_learned_rate_floor"
    const val PROB_FREQUENCY_EXPONENT: String = "mboard_prob_frequency_exponent"
    const val PROB_NEW_WORD_MODE: String = "mboard_prob_new_word_mode"
    const val PROB_CONSCIOUS_MODE: String = "mboard_prob_conscious_mode"

    /** Präfix der Einstellungen je Wörterbuch-Sprache ([DictScale]); Schlüssel = Präfix + Wert + "_" + Sprache. */
    private const val DICT_PREFIX: String = "mboard_dict_"
    private const val DICT_KIND: String = "kind"
    private const val DICT_ANCHOR_SHARE: String = "anchor_share"
    private const val DICT_STEP: String = "step"
    private const val DICT_ANCHOR_RANK: String = "anchor_rank"
    private const val DICT_RANKS_PER_STEP: String = "ranks_per_step"
    private const val DICT_ZIPF_SUM: String = "zipf_sum"

    fun dictKindKey(language: String): String = dictKey(DICT_KIND, language)
    fun dictAnchorShareKey(language: String): String = dictKey(DICT_ANCHOR_SHARE, language)
    fun dictStepKey(language: String): String = dictKey(DICT_STEP, language)
    fun dictAnchorRankKey(language: String): String = dictKey(DICT_ANCHOR_RANK, language)
    fun dictRanksPerStepKey(language: String): String = dictKey(DICT_RANKS_PER_STEP, language)
    fun dictZipfSumKey(language: String): String = dictKey(DICT_ZIPF_SUM, language)

    private fun dictKey(value: String, language: String): String = "$DICT_PREFIX${value}_$language"

    /** Einzige Quelle der Startwerte. */
    val DEFAULTS: CoreConfig = CoreConfig()

    /**
     * Liest die Einstellungen.  Die Eingabe-Dialoge prüfen Wertebereiche; kommt trotzdem ein ungültiger Wert an
     * (z.B. wiederhergestellte Einstellungen), gelten die Startwerte und der Fehler wird geloggt (Tastatur darf nicht abstürzen).
     */
    fun readConfig(prefs: SharedPreferences, languages: Map<String, LanguageDefaults>): CoreConfig = try {
        readStoredConfig(prefs, languages)
    } catch (e: IllegalArgumentException) {
        Log.e(TAG, "invalid settings, using defaults", e)
        defaults(languages)
    }

    /** Startwerte mit denen der Sprachdateien.  WHY nicht [DEFAULTS]: der kennt keine Sprache ([ProbabilityConfig.dictionaryScales]). */
    private fun defaults(languages: Map<String, LanguageDefaults>): CoreConfig =
        CoreConfig(
            probability = ProbabilityConfig(dictionaryScales = LanguageDefaults.scales(languages), newWordShares = LanguageDefaults.newWordShares(languages)),
        )

    private fun readStoredConfig(prefs: SharedPreferences, languages: Map<String, LanguageDefaults>): CoreConfig = CoreConfig(
        shortcutsEnabled = prefs.getBoolean(SHORTCUTS_ENABLED, DEFAULTS.shortcutsEnabled),
        learningEnabled = prefs.getBoolean(LEARNING_ENABLED, DEFAULTS.learningEnabled),
        scoringEnabled = prefs.getBoolean(SCORING_ENABLED, DEFAULTS.scoringEnabled),
        capitalizeSentenceStart = prefs.getBoolean(CAPITALIZE_SENTENCE_START, DEFAULTS.capitalizeSentenceStart),
        joinWordsEnabled = prefs.getBoolean(JOIN_WORDS_ENABLED, DEFAULTS.joinWordsEnabled),
        phaseEnabled = prefs.getBoolean(PHASE_ENABLED, DEFAULTS.phaseEnabled),
        spreadPhaseEnabled = prefs.getBoolean(SPREAD_PHASE_ENABLED, DEFAULTS.spreadPhaseEnabled),
        decideWhileTyping = prefs.getBoolean(DECIDE_WHILE_TYPING, DEFAULTS.decideWhileTyping),
        correctResumedWords = prefs.getBoolean(CORRECT_RESUMED_WORDS, DEFAULTS.correctResumedWords),
        learnSentenceStart = prefs.getBoolean(LEARN_SENTENCE_START, DEFAULTS.learnSentenceStart),
        unlearnReachWords = number(prefs, UNLEARN_REACH_WORDS, DEFAULTS.unlearnReachWords.toDouble()).roundToInt(),
        revertOlderEnabled = prefs.getBoolean(REVERT_OLDER_ENABLED, DEFAULTS.revertOlderEnabled),
        revertOlderWords = number(prefs, REVERT_OLDER_WORDS, DEFAULTS.revertOlderWords.toDouble()).roundToInt(),
        pointsTyped = number(prefs, POINTS_TYPED, DEFAULTS.pointsTyped),
        pointsReverted = number(prefs, POINTS_REVERTED, DEFAULTS.pointsReverted),
        pointsPicked = number(prefs, POINTS_PICKED, DEFAULTS.pointsPicked),
        halfLifeDays = number(prefs, HALF_LIFE_DAYS, DEFAULTS.halfLifeDays),
        candidateMinScore = number(prefs, CANDIDATE_MIN_SCORE, DEFAULTS.candidateMinScore),
        deleteThreshold = number(prefs, DELETE_THRESHOLD, DEFAULTS.deleteThreshold),
        decisionLogEnabled = prefs.getBoolean(DECISION_LOG_ENABLED, DEFAULTS.decisionLogEnabled),
        decisionLogWords = number(prefs, DECISION_LOG_WORDS, DEFAULTS.decisionLogWords.toDouble()).roundToInt(),
        originalSuggestionsConsidered = CoreConfig.storedOriginalSuggestions(
            number(prefs, ORIGINAL_SUGGESTIONS_CONSIDERED, DEFAULTS.originalSuggestionsConsidered.toDouble()).roundToInt(),
        ),
        languageEnabled = prefs.getBoolean(LANGUAGE_ENABLED, DEFAULTS.languageEnabled),
        languageStay = number(prefs, LANGUAGE_STAY, DEFAULTS.languageStay),
        typosEnabled = prefs.getBoolean(TYPOS_ENABLED, DEFAULTS.typosEnabled),
        lettersPerTypo = number(prefs, LETTERS_PER_TYPO, DEFAULTS.lettersPerTypo.toDouble()).roundToInt(),
        touchEnabled = prefs.getBoolean(TOUCH_ENABLED, DEFAULTS.touchEnabled),
        fingerOffsetEnabled = prefs.getBoolean(FINGER_ENABLED, DEFAULTS.fingerOffsetEnabled),
        fingerHalfTaps = number(prefs, FINGER_HALF_TAPS, DEFAULTS.fingerHalfTaps),
        fingerMaxShift = number(prefs, FINGER_MAX_SHIFT, DEFAULTS.fingerMaxShift),
        fingerNeighbourRadius = number(prefs, FINGER_RADIUS, DEFAULTS.fingerNeighbourRadius),
        fingerMaxTapsPerKey = number(prefs, FINGER_MAX_TAPS, DEFAULTS.fingerMaxTapsPerKey),
        keyChoiceEnabled = prefs.getBoolean(KEY_CHOICE_ENABLED, DEFAULTS.keyChoiceEnabled),
        keyChoiceCore = number(prefs, KEY_CHOICE_CORE, DEFAULTS.keyChoiceCore),
        pairsEnabled = prefs.getBoolean(PAIRS_ENABLED, DEFAULTS.pairsEnabled),
        maxPairs = number(prefs, MAX_PAIRS, DEFAULTS.maxPairs.toDouble()).roundToInt(),
        probability = probability(prefs, languages),
    )

    private fun probability(prefs: SharedPreferences, languages: Map<String, LanguageDefaults>): ProbabilityConfig {
        val d: ProbabilityConfig = DEFAULTS.probability
        return d.copy(
            correctionRatio = number(prefs, PROB_CORRECTION_RATIO, d.correctionRatio),
            consciousFactor = number(prefs, PROB_CONSCIOUS_FACTOR, d.consciousFactor),
            consciousMode = byName(prefs, PROB_CONSCIOUS_MODE, ConsciousMode.entries, d.consciousMode),
            pairPriorErrors = number(prefs, PROB_PAIR_PRIOR_ERRORS, d.pairPriorErrors),
            followUpFactor = number(prefs, PROB_FOLLOW_UP, d.followUpFactor),
            caseChanged = number(prefs, PROB_CASE_CHANGED, d.caseChanged),
            accentForgotten = number(prefs, PROB_ACCENT_FORGOTTEN, d.accentForgotten),
            accentForgottenHard = number(prefs, PROB_ACCENT_FORGOTTEN_HARD, d.accentForgottenHard),
            spaceMissing = number(prefs, PROB_SPACE_MISSING, d.spaceMissing),
            compoundMaxParts = compoundMaxParts(prefs, d.compoundMaxParts),
            keyVariantMinFactor = number(prefs, PROB_KEY_VARIANT_MIN, d.keyVariantMinFactor),
            alpha = number(prefs, PROB_ALPHA, d.alpha),
            pairPrior = number(prefs, PROB_PAIR_PRIOR, d.pairPrior),
            pairDiscount = number(prefs, PROB_PAIR_DISCOUNT, d.pairDiscount),
            priorErrors = number(prefs, PROB_PRIOR_ERRORS, d.priorErrors),
            learnedRateFloor = number(prefs, PROB_LEARNED_RATE_FLOOR, d.learnedRateFloor),
            frequencyExponent = number(prefs, PROB_FREQUENCY_EXPONENT, d.frequencyExponent),
            newWordMode = byName(prefs, PROB_NEW_WORD_MODE, RateMode.entries, d.newWordMode),
            newWordShares = LanguageDefaults.newWordShares(languages),
            dictionaryScales = dictionaryScales(prefs, LanguageDefaults.scales(languages)),
        )
    }

    /**
     * Startwerte je Sprache ([defaults], aus den Sprachdateien), überschrieben für jede Sprache mit eigener Einstellung.
     * WHY alle Sprachen mit Einstellung, nicht nur geladene: die Einstellungs-Seite zeigt auch Sprachen, die gerade nicht aktiv sind.
     */
    private fun dictionaryScales(prefs: SharedPreferences, defaults: Map<String, DictScale>): Map<String, DictScale> {
        val configured: Set<String> = prefs.all.keys.filter { it.startsWith(DICT_PREFIX) }.map { it.substringAfterLast('_') }.toSet()
        return defaults + configured.associateWith { dictionaryScale(prefs, it, defaults) }
    }

    /** Skala einer Sprache aus den Einstellungen; fehlende Werte aus [DictScale.templateOf] mit dem Startwert aus [defaults]. */
    fun dictionaryScale(prefs: SharedPreferences, language: String, defaults: Map<String, DictScale>): DictScale {
        val default: DictScale = DictScale.defaultOf(language, defaults)
        val kind: DictScaleKind = byName(prefs, dictKindKey(language), DictScaleKind.entries, default.kind)
        return when (val template: DictScale = DictScale.templateOf(default, kind)) {
            is DictScale.Log -> template.copy(
                anchorShare = number(prefs, dictAnchorShareKey(language), template.anchorShare),
                step = number(prefs, dictStepKey(language), template.step),
            )
            is DictScale.Rank -> template.copy(
                anchorRank = number(prefs, dictAnchorRankKey(language), template.anchorRank),
                ranksPerStep = number(prefs, dictRanksPerStepKey(language), template.ranksPerStep),
                zipfSum = number(prefs, dictZipfSumKey(language), template.zipfSum),
            )
        }
    }

    /**
     * Auswahl, gespeichert als Name ([Enum.name]).  Unbekannter Name -> Fehler, [readConfig] nimmt dann die Startwerte und loggt.
     * WHY Name statt Zahl: Reihenfolge der Auswahl darf sich ändern, ohne gespeicherte Werte umzudeuten.
     */
    private fun <T : Enum<T>> byName(prefs: SharedPreferences, key: String, entries: List<T>, default: T): T {
        val name: String = prefs.getString(key, null) ?: return default
        return entries.firstOrNull { it.name == name } ?: throw IllegalArgumentException("unknown value $name for $key")
    }

    /** Kompositum bis zu so vielen Teilen, gespeichert als Text "1" | "2" | "3" (Auswahlliste); anderer Wert -> Fehler (kein stiller Rückfall). */
    private fun compoundMaxParts(prefs: SharedPreferences, default: Int): Int {
        val text: String = prefs.getString(PROB_COMPOUND_MAX_PARTS, null) ?: return default
        return text.toIntOrNull()?.takeIf { it in 1..3 } ?: throw IllegalArgumentException("unknown value $text for $PROB_COMPOUND_MAX_PARTS")
    }

    /** Zahlen liegen als Text vor (exakte Dezimalwerte, kein Float-Rauschen wie 1,4999). */
    fun number(prefs: SharedPreferences, key: String, default: Double): Double =
        prefs.getString(key, null)?.let { parseNumber(it) } ?: default

    /** Akzeptiert Komma und Punkt; null bei ungültiger Eingabe. */
    fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}
