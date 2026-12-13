package ru.petproject.giribro.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.petproject.giribro.vision.FixationPreset
import java.time.LocalDate

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Период, за который считается статистика. */
enum class StatsPeriod(
    val label: String,
    val caption: String?,
    private val days: Int?
) {
    WEEK("7 дней", "за 7 дней", 7),
    MONTH("30 дней", "за 30 дней", 30),
    QUARTER("3 мес.", "за 3 месяца", 90),
    YEAR("Год", "за год", 365),
    ALL("Всё", null, null);

    /** Начало периода включительно; null — без ограничения по дате. */
    fun startDate(today: LocalDate): LocalDate? =
        days?.let { today.minusDays((it - 1).toLong()) }
}

data class Settings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val weeklyGoal: Int = 3,
    val defaultWeight: Int = 24,
    val statsPeriod: StatsPeriod = StatsPeriod.MONTH,
    /** Порог фиксации вверху, мс. */
    val fixationMs: Int = FixationPreset.DEFAULT_FIXATION_MS,
    /** Фиксация на груди/в стойке, мс (для длинного цикла). */
    val chestFixationMs: Int = FixationPreset.DEFAULT_CHEST_FIXATION_MS,
    /** Угол в локте для фиксации, градусы. */
    val elbowAngleDeg: Int = FixationPreset.DEFAULT_ELBOW_ANGLE_DEG,
    /** Показывать скелет поверх видео. */
    val showSkeleton: Boolean = true,
    /** Звук при засчитанном повторе. */
    val repSound: Boolean = true,
    /** Короткая вибрация при засчитанном повторе. */
    val repVibration: Boolean = true,
    /** Быстрые значения веса/повторов/времени для каждого гиревого упражнения. */
    val quickValues: Map<SectionType, SetQuickValues> = SetQuickValues.defaults,
    /** Названия упражнений ОФП, которые вводил пользователь. */
    val gppExercises: List<String> = emptyList()
)

class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("giribro_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<AthleteProfile> = _profile.asStateFlow()

    var demoSeeded: Boolean
        get() = runCatching { prefs.getBoolean(KEY_DEMO_SEEDED, false) }.getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_DEMO_SEEDED, value).apply()

    /** Первый запуск: подсказки показаны и больше не появляются. */
    var onboardingShown: Boolean
        get() = runCatching { prefs.getBoolean(KEY_ONBOARDING_SHOWN, false) }.getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_SHOWN, value).apply()

    /** Папка SAF для видео подходов; не попадает в резервные копии. */
    var videoFolderUri: String?
        get() = runCatching { prefs.getString(KEY_VIDEO_FOLDER_URI, null) }.getOrNull()
        set(value) {
            val editor = prefs.edit()
            if (value == null) editor.remove(KEY_VIDEO_FOLDER_URI)
            else editor.putString(KEY_VIDEO_FOLDER_URI, value)
            editor.apply()
        }

    private fun load(): Settings = Settings(
        themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.DARK.name)!!)
        }.getOrDefault(ThemeMode.DARK),
        weeklyGoal = readInt(KEY_WEEKLY_GOAL, 3).coerceIn(1, 14),
        defaultWeight = readInt(KEY_DEFAULT_WEIGHT, 24).coerceIn(4, 48),
        statsPeriod = runCatching {
            StatsPeriod.valueOf(prefs.getString(KEY_STATS_PERIOD, StatsPeriod.MONTH.name)!!)
        }.getOrDefault(StatsPeriod.MONTH),
        fixationMs = loadFixationMs(),
        chestFixationMs = readInt(KEY_CHEST_FIXATION_MS, FixationPreset.DEFAULT_CHEST_FIXATION_MS)
            .coerceIn(FixationPreset.MIN_CHEST_FIXATION_MS, FixationPreset.MAX_CHEST_FIXATION_MS),
        elbowAngleDeg = readInt(KEY_ELBOW_ANGLE_DEG, FixationPreset.DEFAULT_ELBOW_ANGLE_DEG)
            .coerceIn(FixationPreset.MIN_ELBOW_ANGLE_DEG, FixationPreset.MAX_ELBOW_ANGLE_DEG),
        showSkeleton = runCatching { prefs.getBoolean(KEY_SHOW_SKELETON, true) }.getOrDefault(true),
        repSound = runCatching { prefs.getBoolean(KEY_REP_SOUND, true) }.getOrDefault(true),
        repVibration = runCatching { prefs.getBoolean(KEY_REP_VIBRATION, true) }.getOrDefault(true),
        quickValues = QUICK_EXERCISES.associateWith { type ->
            loadQuickValues(type)
        },
        gppExercises = SetQuickValues.sanitizeNames(
            runCatching {
                prefs.getStringSet(KEY_GPP_EXERCISES, emptySet()).orEmpty()
            }.getOrDefault(emptySet()).toList()
        )
    )

    private fun loadFixationMs(): Int {
        val storedMs = runCatching {
            if (prefs.contains(KEY_FIXATION_MS)) prefs.getInt(KEY_FIXATION_MS, Int.MIN_VALUE) else Int.MIN_VALUE
        }.getOrDefault(Int.MIN_VALUE)
        if (storedMs != Int.MIN_VALUE) {
            return storedMs.coerceIn(FixationPreset.MIN_FIXATION_MS, FixationPreset.MAX_FIXATION_MS)
        }
        val presetName = runCatching { prefs.getString(KEY_FIXATION_PRESET, null) }.getOrNull()
        return FixationPreset.msFromName(presetName)
    }

    private fun loadQuickValues(type: SectionType): SetQuickValues {
        val fallback = SetQuickValues.forType(type)
        val raw = runCatching {
            prefs.getString(KEY_QUICK_PREFIX + type.name, null)
        }.getOrNull() ?: return fallback
        val parts = raw.split('|')
        if (parts.size != 3) return fallback
        fun parse(values: String, limit: Int): List<Int> = values
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..limit }
            .distinct()
            .take(SetQuickValues.MAX_VALUES)
        return SetQuickValues.sanitize(
            SetQuickValues(
                weights = parse(parts[0], 200),
                reps = parse(parts[1], 999),
                durationsSec = parse(parts[2], 86_400)
            )
        )
    }

    private fun encodeQuickValues(values: SetQuickValues): String = listOf(
        values.weights.joinToString(","),
        values.reps.joinToString(","),
        values.durationsSec.joinToString(",")
    ).joinToString("|")

    /** Сохраняет быстрые значения для одного упражнения. */
    fun setQuickValues(type: SectionType, values: SetQuickValues) {
        val safe = SetQuickValues.sanitize(values)
        val editor = prefs.edit()
            .putString(KEY_QUICK_PREFIX + type.name, encodeQuickValues(safe))
        _state.value = _state.value.copy(
            quickValues = _state.value.quickValues + (type to safe)
        )
        editor.apply()
    }

    /** Запоминает введённое название упражнения ОФП для подсказок. */
    fun addGppExercise(name: String) {
        val value = name.trim().take(SetQuickValues.MAX_NAME_LENGTH)
        if (value.isEmpty()) return
        val current = _state.value.gppExercises
        if (current.any { it.equals(value, ignoreCase = true) }) return
        val updated = (listOf(value) + current).take(SetQuickValues.MAX_GPP_EXERCISES)
        prefs.edit().putStringSet(KEY_GPP_EXERCISES, updated.toSet()).apply()
        _state.value = _state.value.copy(gppExercises = updated)
    }

    private fun loadProfile(): AthleteProfile {
        val gender = runCatching {
            NormGender.valueOf(prefs.getString(KEY_ATHLETE_GENDER, NormGender.MALE.name)!!)
        }.getOrDefault(NormGender.MALE)
        val ageGroup = runCatching {
            NormAgeGroup.valueOf(
                prefs.getString(KEY_ATHLETE_AGE_GROUP, NormAgeGroup.ADULT.name)!!
            )
        }.getOrDefault(NormAgeGroup.ADULT)
        val rawWeight = runCatching { prefs.getFloat(KEY_ATHLETE_WEIGHT, Float.NaN) }
            .getOrDefault(Float.NaN)
        val weight = rawWeight.toDouble().takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        return AthleteProfile(gender = gender, ageGroup = ageGroup, weightKg = weight)
    }

    private fun readInt(key: String, defaultValue: Int): Int =
        runCatching { prefs.getInt(key, defaultValue) }.getOrDefault(defaultValue)

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _state.value = _state.value.copy(themeMode = mode)
    }

    fun setWeeklyGoal(goal: Int) {
        val value = goal.coerceIn(1, 14)
        prefs.edit().putInt(KEY_WEEKLY_GOAL, value).apply()
        _state.value = _state.value.copy(weeklyGoal = value)
    }

    fun setDefaultWeight(weight: Int) {
        val value = weight.coerceIn(4, 48)
        prefs.edit().putInt(KEY_DEFAULT_WEIGHT, value).apply()
        _state.value = _state.value.copy(defaultWeight = value)
    }

    fun setStatsPeriod(period: StatsPeriod) {
        prefs.edit().putString(KEY_STATS_PERIOD, period.name).apply()
        _state.value = _state.value.copy(statsPeriod = period)
    }

    fun setFixationMs(value: Int) {
        val ms = value.coerceIn(FixationPreset.MIN_FIXATION_MS, FixationPreset.MAX_FIXATION_MS)
        prefs.edit().putInt(KEY_FIXATION_MS, ms).apply()
        _state.value = _state.value.copy(fixationMs = ms)
    }

    fun setChestFixationMs(value: Int) {
        val ms = value.coerceIn(FixationPreset.MIN_CHEST_FIXATION_MS, FixationPreset.MAX_CHEST_FIXATION_MS)
        prefs.edit().putInt(KEY_CHEST_FIXATION_MS, ms).apply()
        _state.value = _state.value.copy(chestFixationMs = ms)
    }

    fun setElbowAngleDeg(value: Int) {
        val deg = value.coerceIn(FixationPreset.MIN_ELBOW_ANGLE_DEG, FixationPreset.MAX_ELBOW_ANGLE_DEG)
        prefs.edit().putInt(KEY_ELBOW_ANGLE_DEG, deg).apply()
        _state.value = _state.value.copy(elbowAngleDeg = deg)
    }

    fun setShowSkeleton(value: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_SKELETON, value).apply()
        _state.value = _state.value.copy(showSkeleton = value)
    }

    /** Звук на засчитанный повтор. */
    fun setRepSound(value: Boolean) {
        prefs.edit().putBoolean(KEY_REP_SOUND, value).apply()
        _state.value = _state.value.copy(repSound = value)
    }

    /** Вибрация на засчитанный повтор. */
    fun setRepVibration(value: Boolean) {
        prefs.edit().putBoolean(KEY_REP_VIBRATION, value).apply()
        _state.value = _state.value.copy(repVibration = value)
    }

    fun setAthleteGender(gender: NormGender) {
        prefs.edit().putString(KEY_ATHLETE_GENDER, gender.name).apply()
        _profile.value = _profile.value.copy(gender = gender)
    }

    fun setAthleteAgeGroup(ageGroup: NormAgeGroup) {
        prefs.edit().putString(KEY_ATHLETE_AGE_GROUP, ageGroup.name).apply()
        _profile.value = _profile.value.copy(ageGroup = ageGroup)
    }

    fun setAthleteWeight(weightKg: Double?) {
        val value = weightKg
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        val editor = prefs.edit()
        if (value == null) {
            editor.remove(KEY_ATHLETE_WEIGHT)
        } else {
            editor.putFloat(KEY_ATHLETE_WEIGHT, value.toFloat())
        }
        editor.apply()
        _profile.value = _profile.value.copy(weightKg = value)
    }

    /** Применяет профиль из резервной копии, не трогая настройки копирования. */
    fun applyProfile(profile: AthleteProfile) {
        val value = profile.copy(
            weightKg = profile.weightKg
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        )
        val editor = prefs.edit()
            .putString(KEY_ATHLETE_GENDER, value.gender.name)
            .putString(KEY_ATHLETE_AGE_GROUP, value.ageGroup.name)
        if (value.weightKg == null) {
            editor.remove(KEY_ATHLETE_WEIGHT)
        } else {
            editor.putFloat(KEY_ATHLETE_WEIGHT, value.weightKg.toFloat())
        }
        editor.apply()
        _profile.value = value
    }

    /** Применяет настройки из резервной копии одним пакетом. */
    fun apply(settings: Settings) {
        val value = settings.copy(
            weeklyGoal = settings.weeklyGoal.coerceIn(1, 14),
            defaultWeight = settings.defaultWeight.coerceIn(4, 48),
            fixationMs = settings.fixationMs.coerceIn(
                FixationPreset.MIN_FIXATION_MS, FixationPreset.MAX_FIXATION_MS
            ),
            chestFixationMs = settings.chestFixationMs.coerceIn(
                FixationPreset.MIN_CHEST_FIXATION_MS, FixationPreset.MAX_CHEST_FIXATION_MS
            ),
            elbowAngleDeg = settings.elbowAngleDeg.coerceIn(
                FixationPreset.MIN_ELBOW_ANGLE_DEG, FixationPreset.MAX_ELBOW_ANGLE_DEG
            ),
            quickValues = QUICK_EXERCISES.associateWith { type ->
                SetQuickValues.sanitize(
                    settings.quickValues[type] ?: SetQuickValues.forType(type)
                )
            },
            gppExercises = SetQuickValues.sanitizeNames(settings.gppExercises)
        )
        val editor = prefs.edit()
            .putString(KEY_THEME, value.themeMode.name)
            .putInt(KEY_WEEKLY_GOAL, value.weeklyGoal)
            .putInt(KEY_DEFAULT_WEIGHT, value.defaultWeight)
            .putString(KEY_STATS_PERIOD, value.statsPeriod.name)
            .putInt(KEY_FIXATION_MS, value.fixationMs)
            .putInt(KEY_CHEST_FIXATION_MS, value.chestFixationMs)
            .putInt(KEY_ELBOW_ANGLE_DEG, value.elbowAngleDeg)
            .putBoolean(KEY_SHOW_SKELETON, value.showSkeleton)
            .putBoolean(KEY_REP_SOUND, value.repSound)
            .putBoolean(KEY_REP_VIBRATION, value.repVibration)
        QUICK_EXERCISES.forEach { type ->
            val values = value.quickValues.getValue(type)
            editor.putString(KEY_QUICK_PREFIX + type.name, encodeQuickValues(values))
        }
        editor.putStringSet(KEY_GPP_EXERCISES, value.gppExercises.toSet())
        editor.apply()
        _state.value = value
    }

    private companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_WEEKLY_GOAL = "weekly_goal"
        const val KEY_DEFAULT_WEIGHT = "default_weight"
        const val KEY_STATS_PERIOD = "stats_period"
        const val KEY_FIXATION_PRESET = "fixation_preset" // legacy
        const val KEY_FIXATION_MS = "fixation_ms"
        const val KEY_CHEST_FIXATION_MS = "chest_fixation_ms"
        const val KEY_ELBOW_ANGLE_DEG = "elbow_angle_deg"
        const val KEY_SHOW_SKELETON = "show_skeleton"
        const val KEY_REP_SOUND = "rep_sound"
        const val KEY_REP_VIBRATION = "rep_vibration"
        const val KEY_QUICK_PREFIX = "quick_set_"
        const val KEY_GPP_EXERCISES = "gpp_exercises"
        val QUICK_EXERCISES = listOf(
            SectionType.JERK,
            SectionType.LONG_CYCLE,
            SectionType.SNATCH
        )
        const val KEY_ATHLETE_GENDER = "athlete_gender"
        const val KEY_ATHLETE_AGE_GROUP = "athlete_age_group"
        const val KEY_ATHLETE_WEIGHT = "athlete_weight"
        const val KEY_DEMO_SEEDED = "demo_seeded"
        const val KEY_ONBOARDING_SHOWN = "onboarding_shown"
        const val KEY_VIDEO_FOLDER_URI = "video_folder_uri"
        const val MIN_WEIGHT_KG = 20.0
        const val MAX_WEIGHT_KG = 300.0
    }
}
