package ru.petproject.giribro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.petproject.giribro.data.AccentPalette
import ru.petproject.giribro.data.BottomNavConfig
import ru.petproject.giribro.data.BottomNavItemConfig
import ru.petproject.giribro.data.BottomNavItemId
import ru.petproject.giribro.data.DisciplinePalette
import ru.petproject.giribro.data.ExerciseTemplate
import ru.petproject.giribro.data.SectionType
import ru.petproject.giribro.data.TonnageVisibility

class UiSettingsTest {

    @Test
    fun `tonnage visibility controls each screen independently`() {
        assertTrue(TonnageVisibility.EVERYWHERE.showInDiary)
        assertTrue(TonnageVisibility.EVERYWHERE.showInStats)
        assertTrue(TonnageVisibility.EVERYWHERE.showInWorkout)
        assertTrue(TonnageVisibility.EVERYWHERE.showInCounter)

        assertFalse(TonnageVisibility.STATS_ONLY.showInDiary)
        assertTrue(TonnageVisibility.STATS_ONLY.showInStats)
        assertFalse(TonnageVisibility.STATS_ONLY.showInWorkout)
        assertFalse(TonnageVisibility.STATS_ONLY.showInCounter)

        assertFalse(TonnageVisibility.HIDDEN.showInDiary)
        assertFalse(TonnageVisibility.HIDDEN.showInStats)
        assertFalse(TonnageVisibility.HIDDEN.showInWorkout)
        assertFalse(TonnageVisibility.HIDDEN.showInCounter)
    }

    @Test
    fun `every discipline has an opaque color in every palette`() {
        DisciplinePalette.entries.forEach { palette ->
            SectionType.entries.forEach { type ->
                val argb = palette.colorOf(type)
                assertEquals(0xFF000000L, argb and 0xFF000000L)
            }
        }
    }

    @Test
    fun `palettes give different colors for jerk and snatch`() {
        val classic = DisciplinePalette.CLASSIC
        val contrast = DisciplinePalette.CONTRAST
        val soft = DisciplinePalette.SOFT

        assertTrue(classic.colorOf(SectionType.JERK) != contrast.colorOf(SectionType.JERK))
        assertTrue(classic.colorOf(SectionType.JERK) != soft.colorOf(SectionType.JERK))
        assertTrue(classic.colorOf(SectionType.SNATCH) != classic.colorOf(SectionType.JERK))
    }

    @Test
    fun `accent palette contains the documented options`() {
        assertEquals(
            listOf("Лайм", "Оранжевый", "Синий", "Красный", "Монохром"),
            AccentPalette.entries.map { it.label }
        )
    }

    @Test
    fun `default bottom menu keeps diary first`() {
        assertEquals(
            BottomNavItemId.entries,
            BottomNavConfig.DEFAULT.visibleItems()
        )
        assertEquals(BottomNavItemId.DIARY, BottomNavConfig.DEFAULT.visibleItems().first())
        assertFalse(BottomNavItemId.DIARY.canHide)
    }

    @Test
    fun `bottom menu normalization restores diary and missing items`() {
        val config = BottomNavConfig(
            items = listOf(
                BottomNavItemConfig(BottomNavItemId.DIARY, visible = false),
                BottomNavItemConfig(BottomNavItemId.PROFILE, visible = true)
            )
        )

        val normalized = config.normalized()

        assertTrue(normalized.items.first().id == BottomNavItemId.DIARY)
        assertTrue(normalized.items.first().visible)
        assertEquals(BottomNavItemId.entries.toSet(), normalized.items.map { it.id }.toSet())
        assertEquals(BottomNavItemId.entries.toSet(), normalized.visibleItems().toSet())
        assertEquals(BottomNavItemId.DIARY, normalized.visibleItems().first())
    }

    @Test
    fun `bottom menu normalization resets a layout with too few visible items`() {
        val config = BottomNavConfig(
            items = BottomNavItemId.entries.map { item ->
                BottomNavItemConfig(item, visible = item == BottomNavItemId.DIARY)
            }
        )

        val normalized = config.normalized()

        assertEquals(BottomNavConfig.DEFAULT, normalized)
        assertTrue(normalized.visibleItems().size >= BottomNavConfig.MIN_VISIBLE)
    }

    @Test
    fun `bottom menu keeps a valid reordered layout`() {
        val order = listOf(
            BottomNavItemId.DIARY,
            BottomNavItemId.TIMER,
            BottomNavItemId.STATS,
            BottomNavItemId.PROFILE,
            BottomNavItemId.CAMERA_REP
        )
        val config = BottomNavConfig(items = order.map { BottomNavItemConfig(it, visible = true) })

        assertEquals(order, config.normalized().visibleItems())
    }

    @Test
    fun `bottom nav item is found by route`() {
        assertEquals(BottomNavItemId.DIARY, BottomNavItemId.fromRoute("diary"))
        assertEquals(BottomNavItemId.CAMERA_REP, BottomNavItemId.fromRoute("camera-rep"))
        assertNull(BottomNavItemId.fromRoute("unknown"))
    }

    @Test
    fun `exercise templates are trimmed deduplicated and capped`() {
        val templates = listOf(
            ExerciseTemplate("  Толчок кл.  ", SectionType.JERK),
            ExerciseTemplate("толчок кл.", SectionType.JERK),
            ExerciseTemplate("Толчок кл.", SectionType.SNATCH),
            ExerciseTemplate("   ", SectionType.WARMUP),
            ExerciseTemplate("Рывок АГР", SectionType.SNATCH)
        )

        val sanitized = ExerciseTemplate.sanitize(templates)

        assertEquals(3, sanitized.size)
        assertEquals("Толчок кл.", sanitized[0].name)
        assertEquals(SectionType.JERK, sanitized[0].baseType)
        assertEquals("Толчок кл.", sanitized[1].name)
        assertEquals(SectionType.SNATCH, sanitized[1].baseType)
        assertEquals("Рывок АГР", sanitized[2].name)
    }

    @Test
    fun `exercise template name is limited to the supported length`() {
        val longName = "Я".repeat(ExerciseTemplate.MAX_NAME_LENGTH + 20)
        val sanitized = ExerciseTemplate.sanitize(
            listOf(ExerciseTemplate(longName, SectionType.GPP))
        )

        assertEquals(ExerciseTemplate.MAX_NAME_LENGTH, sanitized.single().name.length)
        assertTrue(ExerciseTemplate.MAX_TEMPLATES >= 3)
    }
}
