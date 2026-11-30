package ru.petproject.giribro

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.petproject.giribro.data.Section
import ru.petproject.giribro.data.SectionType
import ru.petproject.giribro.data.SetEntry
import ru.petproject.giribro.data.Workout
import ru.petproject.giribro.data.WorkoutDraft
import ru.petproject.giribro.data.WorkoutDraftJson
import ru.petproject.giribro.timer.TimerDraftProgress
import ru.petproject.giribro.timer.TimerStepKind
import ru.petproject.giribro.timer.toTimerPlan
import java.time.LocalDate

class TimerDraftProgressTest {

    private val sections = listOf(
        // Пустая секция есть в черновике, но в план таймера не попадает.
        Section(SectionType.WARMUP, emptyList()),
        Section(
            SectionType.JERK,
            listOf(
                SetEntry(24, 10, 0, restSec = 60),
                SetEntry(24, 10, 60, restSec = 90)
            )
        ),
        Section(SectionType.SNATCH, listOf(SetEntry(16, 20, 0)))
    )

    private val workout = Workout(
        id = 0L,
        date = LocalDate.of(2026, 11, 30),
        sections = sections,
        note = ""
    )

    private val draftJson: String
        get() = WorkoutDraftJson.encode(
            WorkoutDraft(date = workout.date, sections = sections)
        )

    private fun durations(raw: String): List<Int> =
        WorkoutDraftJson.decode(raw)?.sections
            ?.filter { it.sets.isNotEmpty() }
            ?.flatMap { section -> section.sets.map { it.durationSec } }
            ?: emptyList()

    @Test
    fun `work step index matches nth set across non-empty sections`() {
        val plan = workout.toTimerPlan(prepSec = 10)
        val workSteps = plan.steps.mapIndexedNotNull { index, step ->
            if (step.kind == TimerStepKind.WORK) index else null
        }

        assertEquals(3, workSteps.size)
        assertEquals(listOf(0, 1, 2), workSteps.map { TimerDraftProgress.workIndex(plan, it) })
    }

    @Test
    fun `preparation and rest steps have no work index`() {
        val plan = workout.toTimerPlan(prepSec = 10)
        val restIndex = plan.steps.indexOfFirst { it.kind == TimerStepKind.REST }

        assertEquals(-1, TimerDraftProgress.workIndex(plan, 0))
        assertEquals(-1, TimerDraftProgress.workIndex(plan, restIndex))
        assertEquals(-1, TimerDraftProgress.workIndex(plan, 999))
    }

    @Test
    fun `measured time is written to the first set without time`() {
        val updated = TimerDraftProgress.recordDuration(draftJson, 0, 75)

        assertEquals(listOf(75, 60, 0), durations(updated))
    }

    @Test
    fun `already set duration is not overwritten`() {
        val updated = TimerDraftProgress.recordDuration(draftJson, 1, 75)

        assertEquals(listOf(0, 60, 0), durations(updated))
    }

    @Test
    fun `measured time can be written to a set in another section`() {
        val updated = TimerDraftProgress.recordDuration(draftJson, 2, 130)

        assertEquals(listOf(0, 60, 130), durations(updated))
    }

    @Test
    fun `bad input leaves draft untouched`() {
        val original = draftJson

        assertEquals(original, TimerDraftProgress.recordDuration(original, -1, 60))
        assertEquals(original, TimerDraftProgress.recordDuration(original, 9, 60))
        assertEquals(original, TimerDraftProgress.recordDuration(original, 0, 0))
        assertEquals("{", TimerDraftProgress.recordDuration("{", 0, 60))
    }
}
