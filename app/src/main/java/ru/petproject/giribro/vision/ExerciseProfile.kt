package ru.petproject.giribro.vision

import ru.petproject.giribro.data.SectionType

/** Упражнения, для которых работает автоподсчёт. */
enum class RepExercise(
    val label: String,
    val short: String,
    val sectionType: SectionType
) {
    JERK("Толчок", "Толчок", SectionType.JERK),
    LONG_CYCLE("Длинный цикл", "ДЦ", SectionType.LONG_CYCLE),
    SNATCH("Рывок", "Рывок", SectionType.SNATCH);

    companion object {
        /** Упражнение для раздела тренировки; `null`, если автоподсчёт не работает. */
        fun fromSection(type: SectionType): RepExercise? =
            entries.firstOrNull { it.sectionType == type }
    }
}

/**
 * Старые пресеты фиксации. Оставлены для чтения резервных копий.
 * Новые настройки хранят порог в миллисекундах.
 */
enum class FixationPreset(
    val seconds: Float,
    val label: String,
    val hint: String
) {
    TRAINING(0.4f, "Тренировочный", "0,4 с — быстрый счёт"),
    STRICT(0.6f, "Строгий", "0,6 с — чуть строже"),
    COMPETITION(0.8f, "Соревновательный", "0,8 с — как у судьи");

    companion object {
        fun fromName(name: String?): FixationPreset =
            entries.firstOrNull { it.name == name } ?: COMPETITION

        /** Миграция старого пресета в миллисекунды. */
        fun msFromName(name: String?): Int = when (name) {
            TRAINING.name -> 400
            STRICT.name -> 600
            COMPETITION.name -> 800
            else -> DEFAULT_FIXATION_MS
        }

        const val DEFAULT_FIXATION_MS = 250
        const val MIN_FIXATION_MS = 1
        const val MAX_FIXATION_MS = 1500
        const val JUDGE_HINT_MS_MIN = 700
        const val JUDGE_HINT_MS_MAX = 800
        const val DEFAULT_CHEST_FIXATION_MS = 100
        const val MIN_CHEST_FIXATION_MS = 1
        const val MAX_CHEST_FIXATION_MS = 1500
        const val DEFAULT_ELBOW_ANGLE_DEG = 138
        const val MIN_ELBOW_ANGLE_DEG = 90
        const val MAX_ELBOW_ANGLE_DEG = 180
    }
}

/**
 * Техника, которая определяет, когда засчитывать повтор и когда можно
 * начинать следующий. Задаётся упражнением и не зависит от настроек.
 */
enum class RepTechnique {
    /**
     * Толчок: короткое подтверждение замка (как в ДЦ), но следующий повтор
     * возможен просто после ухода кистей вниз — без возврата в вис.
     */
    SHORT_LOCKOUT,

    /**
     * Длинный цикл: замок → сброс в вис → заброс на грудь → новый замок.
     * Гири уходят вниз сразу, поэтому верхняя точка подтверждается коротко,
     * а следующий повтор возможен только после виса.
     */
    FULL_CYCLE,

    /** Рывок: руки работают поочерёдно, вторая блокируется до её опускания. */
    ALTERNATING
}

/**
 * Настройки распознавания для конкретного упражнения.
 *
 * Пороги заданы в долях длины корпуса, а не в пикселях: так они не зависят от
 * расстояния до телефона и его камеры.
 */
data class ExerciseProfile(
    val exercise: RepExercise,
    val fixationSec: Float,
    /** Толчок и ДЦ считаются по двум рукам, рывок — по каждой отдельно. */
    val bothHands: Boolean,
    val minRepIntervalSec: Float,
    /**
     * Резервный порог «кисть выше плеча», если точка головы не видна.
     * Основной признак замка — кисть выше носа/головы.
     */
    val wristAboveShoulderRatio: Float,
    /** Минимальный угол локтя, чтобы считать руку выпрямленной. */
    val elbowStraightDeg: Float,
    /** Допустимый наклон корпуса от вертикали. */
    val maxTorsoTiltDeg: Float,
    /** Сколько ждать, прежде чем считать, что рука реально ушла вниз. */
    val topGraceMs: Long,
    /** Пауза после повтора, чтобы не посчитать его дважды. */
    val releaseMs: Long,
    /** Минимальная фиксация на груди (стойка/вис-переход) для полного цикла. */
    val chestFixationMs: Long = FixationPreset.DEFAULT_CHEST_FIXATION_MS.toLong(),
    /** Техника повтора: замок, полный цикл или попеременная работа рук. */
    val technique: RepTechnique
) {
    val fixationMs: Long get() = (fixationSec * 1000f).toLong()
    val minRepIntervalMs: Long get() = (minRepIntervalSec * 1000f).toLong()

    /**
     * Время подтверждения верхней точки. Настраивается пользователем
     * (бегунок "Порог фиксации") и применяется напрямую.
     */
    val effectiveFixationSec: Float
        get() = fixationSec

    val effectiveFixationMs: Long get() = fixationMs

    /** В ДЦ новый повтор возможен только после возврата гирь в вис. */
    val rearmRequiresHang: Boolean get() = technique == RepTechnique.FULL_CYCLE

    /** В рывке вторая рука не должна фиксироваться, пока первая не опустилась. */
    val alternateSides: Boolean get() = technique == RepTechnique.ALTERNATING

    companion object {
        fun of(
            exercise: RepExercise,
            fixationMs: Int = FixationPreset.DEFAULT_FIXATION_MS,
            chestFixationMs: Int = FixationPreset.DEFAULT_CHEST_FIXATION_MS,
            elbowAngleDeg: Int = FixationPreset.DEFAULT_ELBOW_ANGLE_DEG
        ): ExerciseProfile {
            val fixationSec = fixationMs.coerceIn(
                FixationPreset.MIN_FIXATION_MS,
                FixationPreset.MAX_FIXATION_MS
            ) / 1000f
            val elbow = elbowAngleDeg.coerceIn(
                FixationPreset.MIN_ELBOW_ANGLE_DEG,
                FixationPreset.MAX_ELBOW_ANGLE_DEG
            ).toFloat()
            val chestMs = chestFixationMs.coerceIn(
                FixationPreset.MIN_CHEST_FIXATION_MS,
                FixationPreset.MAX_CHEST_FIXATION_MS
            ).toLong()
            return when (exercise) {
                // Толчок считаем по той же схеме, что ДЦ (короткое подтверждение
                // замка и такие же пороги), но без требования сброса в вис.
                RepExercise.JERK -> ExerciseProfile(
                    exercise = exercise,
                    fixationSec = fixationSec,
                    bothHands = true,
                    minRepIntervalSec = 1.0f,
                    wristAboveShoulderRatio = 0.45f,
                    elbowStraightDeg = elbow,
                    maxTorsoTiltDeg = 30f,
                    topGraceMs = 180,
                    releaseMs = 300,
                    chestFixationMs = chestMs,
                    technique = RepTechnique.SHORT_LOCKOUT
                )

                RepExercise.LONG_CYCLE -> ExerciseProfile(
                    exercise = exercise,
                    fixationSec = fixationSec,
                    bothHands = true,
                    minRepIntervalSec = 1.0f,
                    wristAboveShoulderRatio = 0.45f,
                    elbowStraightDeg = elbow,
                    maxTorsoTiltDeg = 30f,
                    topGraceMs = 180,
                    releaseMs = 300,
                    chestFixationMs = chestMs,
                    technique = RepTechnique.FULL_CYCLE
                )

                RepExercise.SNATCH -> ExerciseProfile(
                    exercise = exercise,
                    fixationSec = fixationSec,
                    bothHands = false,
                    minRepIntervalSec = 0.9f,
                    wristAboveShoulderRatio = 0.40f,
                    elbowStraightDeg = elbow,
                    maxTorsoTiltDeg = 30f,
                    topGraceMs = 220,
                    releaseMs = 250,
                    chestFixationMs = chestMs,
                    technique = RepTechnique.ALTERNATING
                )
            }
        }

        /** Совместимость со старыми пресетами (резервные копии/старый код). */
        fun of(exercise: RepExercise, preset: FixationPreset): ExerciseProfile =
            of(exercise, fixationMs = (preset.seconds * 1000f).toInt())
    }
}

enum class Side { LEFT, RIGHT, BOTH }
