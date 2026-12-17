package ru.petproject.giribro.data

/** Где показывать поднятый тоннаж. */
enum class TonnageVisibility(val label: String) {
    EVERYWHERE("Везде"),
    STATS_ONLY("Только в статистике"),
    HIDDEN("Скрыть");

    val showInDiary: Boolean get() = this == EVERYWHERE
    val showInStats: Boolean get() = this == EVERYWHERE || this == STATS_ONLY
    val showInWorkout: Boolean get() = this == EVERYWHERE
    val showInCounter: Boolean get() = this == EVERYWHERE
}

/** Акцентная палитра приложения. */
enum class AccentPalette(val label: String) {
    LIME("Лайм"),
    ORANGE("Оранжевый"),
    BLUE("Синий"),
    RED("Красный"),
    MONO("Монохром")
}

/** Палитра цветов дисциплин. */
enum class DisciplinePalette(val label: String) {
    CLASSIC("Классика"),
    CONTRAST("Контрастная"),
    SOFT("Мягкая");

    /** ARGB-код цвета упражнения; общий для Compose и PNG-карточки. */
    fun colorOf(type: SectionType): Long = when (this) {
        CLASSIC -> when (type) {
            SectionType.WARMUP -> 0xFF9CCC65
            SectionType.JERK -> 0xFFD4FF4F
            SectionType.SNATCH -> 0xFFFFC46B
            SectionType.LONG_CYCLE -> 0xFF7FD1FF
            SectionType.SWINGS -> 0xFFFF9E80
            SectionType.GPP -> 0xFFC9A6FF
            SectionType.COOLDOWN -> 0xFF9BB0A0
        }
        CONTRAST -> when (type) {
            SectionType.WARMUP -> 0xFF7CB342
            SectionType.JERK -> 0xFFFFD600
            SectionType.SNATCH -> 0xFFFF6D00
            SectionType.LONG_CYCLE -> 0xFF00B0FF
            SectionType.SWINGS -> 0xFFFF5252
            SectionType.GPP -> 0xFFE040FB
            SectionType.COOLDOWN -> 0xFF26A69A
        }
        SOFT -> when (type) {
            SectionType.WARMUP -> 0xFFB7D7A8
            SectionType.JERK -> 0xFFE6EE9C
            SectionType.SNATCH -> 0xFFFFCC80
            SectionType.LONG_CYCLE -> 0xFF90CAF9
            SectionType.SWINGS -> 0xFFFFAB91
            SectionType.GPP -> 0xFFCE93D8
            SectionType.COOLDOWN -> 0xFFB0BEC5
        }
    }
}

/** Элементы нижнего меню. */
enum class BottomNavItemId(
    val label: String,
    val route: String,
    val canHide: Boolean,
    val accent: Boolean = false
) {
    DIARY("Дневник", "diary", canHide = false),
    STATS("Метрики", "stats", canHide = true),
    CAMERA_REP("Счётчик", "camera-rep", canHide = true, accent = true),
    TIMER("Таймер", "timer", canHide = true),
    PROFILE("Профиль", "profile", canHide = true);

    companion object {
        val defaultOrder: List<BottomNavItemId> = entries.toList()

        fun fromRoute(route: String): BottomNavItemId? = entries.firstOrNull { it.route == route }
    }
}

data class BottomNavItemConfig(
    val id: BottomNavItemId,
    val visible: Boolean = true
)

data class BottomNavConfig(
    val items: List<BottomNavItemConfig> = BottomNavItemId.defaultOrder.map {
        BottomNavItemConfig(it, visible = true)
    }
) {
    fun visibleItems(): List<BottomNavItemId> =
        items.filter { it.visible && it.id != BottomNavItemId.DIARY }
            .map { it.id }
            .let { visible -> listOf(BottomNavItemId.DIARY) + visible }
            .ifEmpty { listOf(BottomNavItemId.DIARY, BottomNavItemId.STATS, BottomNavItemId.PROFILE) }

    fun normalized(): BottomNavConfig {
        val known = items.map { it.id }.toSet()
        val merged = items.filter { it.id != BottomNavItemId.DIARY }.toMutableList()
        BottomNavItemId.defaultOrder.forEach { id ->
            if (id != BottomNavItemId.DIARY && id !in known) {
                merged += BottomNavItemConfig(id, visible = true)
            }
        }
        val normalized = listOf(BottomNavItemConfig(BottomNavItemId.DIARY, visible = true)) + merged
        val visibleCount = normalized.count { it.visible }
        return if (visibleCount >= MIN_VISIBLE) copy(items = normalized)
        else copy(items = BottomNavItemId.defaultOrder.map { BottomNavItemConfig(it, true) })
    }

    companion object {
        const val MIN_VISIBLE = 3
        val DEFAULT = BottomNavConfig()

        fun sanitize(config: BottomNavConfig): BottomNavConfig = config.normalized()
    }
}

/** Пользовательский шаблон упражнения поверх базового типа. */
data class ExerciseTemplate(
    val name: String,
    val baseType: SectionType
) {
    companion object {
        const val MAX_NAME_LENGTH = 48
        const val MAX_TEMPLATES = 30

        fun sanitize(templates: List<ExerciseTemplate>): List<ExerciseTemplate> = templates
            .map { it.copy(name = it.name.trim().take(MAX_NAME_LENGTH)) }
            .filter { it.name.isNotEmpty() }
            .distinctBy { it.name.lowercase() to it.baseType }
            .take(MAX_TEMPLATES)
    }
}
