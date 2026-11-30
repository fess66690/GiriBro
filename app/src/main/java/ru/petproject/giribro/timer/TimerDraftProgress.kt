package ru.petproject.giribro.timer

import ru.petproject.giribro.data.WorkoutDraftJson
import ru.petproject.giribro.data.WorkoutValidator

/**
 * Связь между шагами таймера и подходами черновика.
 *
 * `Workout.toTimerPlan()` создаёт по одному шагу WORK на каждый непустой подход
 * в том же порядке, в каком подходы лежат в черновике. Пустые секции игнорируются
 * и там, и здесь, поэтому номер рабочего шага однозначно определяет подход.
 */
object TimerDraftProgress {

    /** Номер рабочего подхода (с нуля) для текущего шага; -1 — шаг не рабочий. */
    fun workIndex(plan: TimerPlan?, stepIndex: Int): Int {
        if (plan == null || stepIndex < 0) return -1
        val steps = plan.steps
        if (stepIndex >= steps.size || steps[stepIndex].kind != TimerStepKind.WORK) return -1
        return steps.take(stepIndex).count { it.kind == TimerStepKind.WORK }
    }

    /**
     * Записывает измеренное время в N-й рабочий подход черновика.
     * Уже заданное время не перезаписываем: секундомер предназначен для подходов,
     * у которых времени не было.
     */
    fun recordDuration(draftJson: String, workIndex: Int, durationSec: Int): String {
        if (draftJson.isBlank() || workIndex < 0 || durationSec <= 0) return draftJson
        val safeDuration = durationSec.coerceIn(1, WorkoutValidator.MAX_DURATION_SEC)
        val draft = WorkoutDraftJson.decode(draftJson) ?: return draftJson

        var remaining = workIndex
        var found = false
        val sections = draft.sections.map { section ->
            section.copy(
                sets = section.sets.map { set ->
                    when {
                        found -> set
                        section.sets.isEmpty() -> set
                        remaining > 0 -> {
                            remaining--
                            set
                        }
                        else -> {
                            found = true
                            remaining = -1
                            if (set.durationSec > 0) set else set.copy(durationSec = safeDuration)
                        }
                    }
                }
            )
        }
        if (!found) return draftJson
        return WorkoutDraftJson.encode(draft.copy(sections = sections))
    }
}
