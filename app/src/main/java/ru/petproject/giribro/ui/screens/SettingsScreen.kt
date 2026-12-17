package ru.petproject.giribro.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.petproject.giribro.AppViewModel
import ru.petproject.giribro.BuildConfig
import ru.petproject.giribro.data.AccentPalette
import ru.petproject.giribro.data.BottomNavConfig
import ru.petproject.giribro.data.BottomNavItemConfig
import ru.petproject.giribro.data.BottomNavItemId
import ru.petproject.giribro.data.DiaryBackupJson
import ru.petproject.giribro.data.DisciplinePalette
import ru.petproject.giribro.data.ExerciseTemplate
import ru.petproject.giribro.data.NormAgeGroup
import ru.petproject.giribro.data.NormBook
import ru.petproject.giribro.data.NormGender
import ru.petproject.giribro.data.SectionType
import ru.petproject.giribro.data.SetQuickValues
import ru.petproject.giribro.data.ThemeMode
import ru.petproject.giribro.data.TonnageVisibility
import ru.petproject.giribro.data.asBodyNumber
import ru.petproject.giribro.logging.AppLog
import ru.petproject.giribro.logging.AuthorContacts
import ru.petproject.giribro.logging.LogSharing
import ru.petproject.giribro.timer.CountdownSignal
import ru.petproject.giribro.ui.components.SectionTitle
import ru.petproject.giribro.util.pluralRu
import ru.petproject.giribro.util.ruDayMonth
import ru.petproject.giribro.vision.FixationPreset
import java.time.Instant
import java.time.ZoneId

private enum class SettingsTab(val label: String) {
    PROFILE("Профиль"),
    APPEARANCE("Оформление"),
    TRAINING("Тренировочный процесс"),
    COUNTER("Счётчик"),
    BACKUP("Восстановление и сброс")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: (() -> Unit)? = null,
    onOpenCameraCount: (() -> Unit)? = null
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val backupState by vm.backupState.collectAsStateWithLifecycle()
    val backupBusy by vm.backupBusy.collectAsStateWithLifecycle()
    val pendingImport by vm.pendingImport.collectAsStateWithLifecycle()
    val passwordRequired by vm.backupPasswordRequired.collectAsStateWithLifecycle()
    val passwordError by vm.backupPasswordError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var importPassword by remember { mutableStateOf("") }

    fun openExternal(intent: Intent, errorMessage: String, successMessage: String? = null) {
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Открыть с помощью"))
        }.onSuccess {
            if (successMessage != null) vm.showInfo(successMessage)
        }.onFailure { error ->
            AppLog.e("Settings", errorMessage, error)
            vm.showError(errorMessage)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DiaryBackupJson.MIME_TYPE)
    ) { uri -> uri?.let(vm::exportBackup) }
    val logsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching { LogSharing.saveLogs(context, uri) }
                .onSuccess { vm.showInfo("Архив логов сохранён") }
                .onFailure { error ->
                    AppLog.e("Settings", "Не удалось сохранить логи", error)
                    vm.showError("Не удалось сохранить логи")
                }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(vm::loadBackup) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun requestAutoBackupPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val autoFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            vm.enableAutoBackup(uri)
            requestAutoBackupPermission()
        }
    }

    LaunchedEffect(passwordRequired) { if (passwordRequired) importPassword = "" }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text("Настройки", style = MaterialTheme.typography.headlineMedium)
            }
        }

        item {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 0.dp,
                containerColor = MaterialTheme.colorScheme.background,
                divider = {}
            ) {
                SettingsTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(tab.label, maxLines = 1) }
                    )
                }
            }
        }

        when (SettingsTab.entries[selectedTab]) {
            SettingsTab.PROFILE -> {
                item { ProfileSettingsCard(vm, profile) }
                item { GoalAndWeightCard(vm, settings) }
            }

            SettingsTab.APPEARANCE -> {
                item { AppearanceCard(vm, settings) }
                item { TonnageVisibilityCard(vm, settings) }
                item { BottomNavCard(vm, settings) }
            }

            SettingsTab.TRAINING -> {
                item { QuickValuesCard(vm, settings) }
                item { ExerciseTemplatesCard(vm, settings) }
            }

            SettingsTab.COUNTER -> {
                item { CounterSettingsCard(vm, settings, context, onOpenCameraCount) }
            }

            SettingsTab.BACKUP -> {
                item {
                    BackupCard(
                        backupState = backupState,
                        backupBusy = backupBusy,
                        onExport = { exportLauncher.launch(DiaryBackupJson.suggestedFileName()) },
                        onImport = {
                            importLauncher.launch(arrayOf(DiaryBackupJson.MIME_TYPE, "text/plain", "application/octet-stream"))
                        },
                        onPassword = { showPasswordDialog = true },
                        onAutoToggle = { enabled ->
                            if (enabled) autoFolderLauncher.launch(null) else vm.disableAutoBackup()
                        },
                        onAutoNow = vm::runAutoBackupNow,
                        onChangeFolder = { autoFolderLauncher.launch(null) }
                    )
                }
                item { AboutCard() }
                item { ContactCard(openExternal = ::openExternal, logsLauncher = logsLauncher, context = context, vm = vm) }
                item { DocumentsCard(onShowPrivacy = { showPrivacyPolicy = true }) }
                item {
                    OutlinedButton(onClick = { showClearDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Очистить дневник", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    pendingImport?.let { backup ->
        val count = backup.workouts.size
        val word = pluralRu(count, "тренировка", "тренировки", "тренировок")
        val bodyCount = backup.bodyMeasurements.size
        val bodyWord = pluralRu(bodyCount, "замер", "замера", "замеров")
        val savedAt = backup.exportedAt.takeIf { it > 0 }?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().ruDayMonth()
        }
        val source = if (savedAt != null) ", сохранена $savedAt" else ""
        AlertDialog(
            onDismissRequest = { if (!backupBusy) vm.cancelImport() },
            title = { Text("Восстановить копию?") },
            text = { Text("В копии: $count $word и $bodyCount $bodyWord$source. Текущий дневник, замеры, профиль и настройки будут заменены. Отменить это действие нельзя.") },
            confirmButton = {
                TextButton(onClick = { vm.confirmImport() }, enabled = !backupBusy) {
                    Text(if (backupBusy) "Восстанавливаем…" else "Восстановить")
                }
            },
            dismissButton = { TextButton(onClick = { vm.cancelImport() }, enabled = !backupBusy) { Text("Отмена") } }
        )
    }

    if (showPasswordDialog) {
        BackupPasswordDialog(
            hasPassword = backupState.passwordEnabled,
            onDismiss = { showPasswordDialog = false },
            onSave = { password -> vm.setBackupPassword(password); showPasswordDialog = false },
            onRemove = { vm.setBackupPassword(null); showPasswordDialog = false }
        )
    }

    if (passwordRequired) {
        AlertDialog(
            onDismissRequest = { if (!backupBusy) vm.cancelBackupPassword() },
            title = { Text("Копия защищена паролем") },
            text = {
                Column {
                    Text("Введите пароль, который был задан при сохранении копии.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it },
                        label = { Text("Пароль") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = passwordError != null,
                        supportingText = { passwordError?.let { Text(it) } }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.submitBackupPassword(importPassword) }, enabled = !backupBusy) {
                    Text(if (backupBusy) "Проверяем…" else "Открыть")
                }
            },
            dismissButton = { TextButton(onClick = vm::cancelBackupPassword, enabled = !backupBusy) { Text("Отмена") } }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Очистить дневник?") },
            text = { Text("Все тренировки и замеры тела будут удалены с этого устройства. Отменить действие нельзя.") },
            confirmButton = { TextButton(onClick = { vm.clearAll(); showClearDialog = false }) { Text("Удалить", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { showClearDialog = false }) { Text("Отмена") } }
        )
    }

    if (showPrivacyPolicy) PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileSettingsCard(
    vm: AppViewModel,
    profile: ru.petproject.giribro.data.AthleteProfile
) {
    SettingsCard("Профиль спортсмена") {
        Text(
            "Пол, возрастная группа и вес подставляются в нормативы ЕВСК.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Text("Пол", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NormGender.entries.forEach { gender ->
                FilterChip(selected = profile.gender == gender, onClick = { vm.setAthleteGender(gender) }, label = { Text(gender.label) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Возрастная группа", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NormAgeGroup.entries.forEach { ageGroup ->
                FilterChip(selected = profile.ageGroup == ageGroup, onClick = { vm.setAthleteAgeGroup(ageGroup) }, label = { Text(ageGroup.label) })
            }
        }
        Text("У юношеской группы в таблицах показываются юношеские разряды.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        var weightText by remember(profile.weightKg) { mutableStateOf(profile.weightKg?.asBodyNumber() ?: "") }
        val parsedWeight = NormBook.parseWeight(weightText)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = weightText,
                onValueChange = { value -> if (value.length <= 6 && value.all { it.isDigit() || it == ',' || it == '.' }) weightText = value },
                label = { Text("Вес, кг") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { vm.setAthleteWeight(parsedWeight) }, enabled = weightText.isBlank() || parsedWeight != null) {
                Text("Сохранить")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalAndWeightCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    SettingsCard("Цель и вес по умолчанию") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Тренировок в неделю", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.setWeeklyGoal(settings.weeklyGoal - 1) }) { Text("−", style = MaterialTheme.typography.headlineMedium) }
            Text("${settings.weeklyGoal}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(40.dp), textAlign = TextAlign.Center)
            IconButton(onClick = { vm.setWeeklyGoal(settings.weeklyGoal + 1) }) { Text("+", style = MaterialTheme.typography.headlineMedium) }
        }
        Text("Серия считается по неделям, где выполнено не меньше этой цели.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text("Основной вес гирь", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(12, 16, 20, 24, 28, 32).forEach { weight ->
                FilterChip(selected = settings.defaultWeight == weight, onClick = { vm.setDefaultWeight(weight) }, label = { Text("$weight кг") })
            }
        }
        Text("Подставляется по умолчанию при добавлении подхода.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    SettingsCard("Оформление") {
        Text("Тема", style = MaterialTheme.typography.labelLarge)
        listOf(ThemeMode.SYSTEM to "Как в системе", ThemeMode.DARK to "Тёмная", ThemeMode.LIGHT to "Светлая").forEach { (mode, label) ->
            Row(Modifier.fillMaxWidth().clickable { vm.setTheme(mode) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = settings.themeMode == mode, onClick = { vm.setTheme(mode) })
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Акцент приложения", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            AccentPalette.entries.forEach { palette ->
                FilterChip(selected = settings.accentPalette == palette, onClick = { vm.setAccentPalette(palette) }, label = { Text(palette.label) })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Цвета дисциплин", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DisciplinePalette.entries.forEach { palette ->
                FilterChip(selected = settings.disciplinePalette == palette, onClick = { vm.setDisciplinePalette(palette) }, label = { Text(palette.label) })
            }
        }
        Text("Базовое — классические цвета GiriBro. Палитра применяется к акценту и цветам упражнений.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TonnageVisibilityCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    SettingsCard("Отображение тоннажа") {
        Text("Для кого-то тоннаж не важен. Можно скрыть его или оставить только в статистике.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        TonnageVisibility.entries.forEach { option ->
            Row(Modifier.fillMaxWidth().clickable { vm.setTonnageVisibility(option) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = settings.tonnageVisibility == option, onClick = { vm.setTonnageVisibility(option) })
                Text(option.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun BottomNavCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    val config = settings.bottomNavConfig.normalized()
    SettingsCard("Нижнее меню") {
        Text("Выберите, какие разделы показывать, и их порядок. «Дневник» всегда остаётся первым.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        config.items.forEachIndexed { index, item ->
            val visibleCount = config.items.count { it.visible }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.id.label, style = MaterialTheme.typography.bodyLarge)
                    if (!item.id.canHide) Text("Обязательный раздел", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {
                    if (index > 1) {
                        val list = config.items.toMutableList()
                        val moved = list.removeAt(index)
                        list.add(index - 1, moved)
                        vm.setBottomNavConfig(BottomNavConfig(list))
                    }
                }, enabled = index > 1) { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Выше") }
                IconButton(onClick = {
                    if (index > 0 && index < config.items.lastIndex) {
                        val list = config.items.toMutableList()
                        val moved = list.removeAt(index)
                        list.add(index + 1, moved)
                        vm.setBottomNavConfig(BottomNavConfig(list))
                    }
                }, enabled = index > 0 && index < config.items.lastIndex) { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Ниже") }
                Switch(
                    checked = item.visible,
                    onCheckedChange = { checked ->
                        if (!item.id.canHide) return@Switch
                        if (!checked && visibleCount <= BottomNavConfig.MIN_VISIBLE) return@Switch
                        val list = config.items.toMutableList()
                        list[index] = item.copy(visible = checked)
                        vm.setBottomNavConfig(BottomNavConfig(list))
                    },
                    enabled = item.id.canHide && (item.visible.not() || visibleCount > BottomNavConfig.MIN_VISIBLE)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickValuesCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    var quickExercise by remember { mutableStateOf(SectionType.JERK) }
    var quickWeights by remember { mutableStateOf("") }
    var quickReps by remember { mutableStateOf("") }
    var quickDurations by remember { mutableStateOf("") }
    LaunchedEffect(quickExercise, settings.quickValues[quickExercise]) {
        val values = settings.quickValues[quickExercise] ?: SetQuickValues.forType(quickExercise)
        quickWeights = values.weights.joinToString(", ")
        quickReps = values.reps.joinToString(", ")
        quickDurations = values.durationsSec.joinToString(", ")
    }
    SettingsCard("Быстрые значения подходов") {
        Text("Списки для толчка, ДЦ и рывка. Значения вводятся через запятую.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(SectionType.JERK, SectionType.LONG_CYCLE, SectionType.SNATCH).forEach { type ->
                FilterChip(selected = quickExercise == type, onClick = { quickExercise = type }, label = { Text(type.short) })
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = quickWeights, onValueChange = { quickWeights = it }, label = { Text("Вес, кг") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = quickReps, onValueChange = { quickReps = it }, label = { Text("Повторы") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = quickDurations, onValueChange = { quickDurations = it }, label = { Text("Время, секунды") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Text("Например, время: 30, 60, 120, 180, 300, 600 (секунды).", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            vm.setQuickValues(quickExercise, SetQuickValues(weights = parseQuickValues(quickWeights), reps = parseQuickValues(quickReps), durationsSec = parseQuickValues(quickDurations)))
        }) { Text("Сохранить") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseTemplatesCard(vm: AppViewModel, settings: ru.petproject.giribro.data.Settings) {
    var newName by remember { mutableStateOf("") }
    var newBaseType by remember { mutableStateOf(SectionType.JERK) }
    SettingsCard("Шаблоны упражнений") {
        Text(
            "Добавьте свои названия поверх базовых типов. Например: «Толчок кл.», «Рывок АГР», «1 мах + 1 рывок кл.». " +
                "Базовый тип нужен для правильной статистики и тонны.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        if (settings.exerciseTemplates.isEmpty()) {
            Text("Пока нет своих шаблонов.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            settings.exerciseTemplates.forEachIndexed { index, template ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(template.name, style = MaterialTheme.typography.bodyLarge)
                        Text("База: ${template.baseType.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        val list = settings.exerciseTemplates.toMutableList()
                        if (index > 0) { val m = list.removeAt(index); list.add(index - 1, m); vm.setExerciseTemplates(list) }
                    }, enabled = index > 0) { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Выше") }
                    IconButton(onClick = {
                        val list = settings.exerciseTemplates.toMutableList()
                        if (index < list.lastIndex) { val m = list.removeAt(index); list.add(index + 1, m); vm.setExerciseTemplates(list) }
                    }, enabled = index < settings.exerciseTemplates.lastIndex) { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Ниже") }
                    IconButton(onClick = { vm.setExerciseTemplates(settings.exerciseTemplates.filterIndexed { i, _ -> i != index }) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error)
                    }
                }
                if (index < settings.exerciseTemplates.lastIndex) HorizontalDivider()
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = newName, onValueChange = { if (it.length <= ExerciseTemplate.MAX_NAME_LENGTH) newName = it }, label = { Text("Название шаблона") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Text("Базовый тип", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionType.ordered.forEach { type ->
                FilterChip(selected = newBaseType == type, onClick = { newBaseType = type }, label = { Text(type.short) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            val name = newName.trim()
            if (name.isNotEmpty()) {
                vm.setExerciseTemplates(settings.exerciseTemplates + ExerciseTemplate(name = name, baseType = newBaseType))
                newName = ""
            }
        }, enabled = newName.isNotBlank()) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Добавить шаблон")
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CounterSettingsCard(
    vm: AppViewModel,
    settings: ru.petproject.giribro.data.Settings,
    context: android.content.Context,
    onOpenCameraCount: (() -> Unit)?
) {
    SettingsCard("Счётчик повторов по камере") {
        Text(
            "Фронтальная камера считает толчок, длинный цикл и рывок по скелету. " +
                "В режиме подхода «Запись» видео сохраняется только в выбранную вами папку; в режиме «Счёт» видео не записывается.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Text("Порог фиксации: ${settings.fixationMs} мс", style = MaterialTheme.typography.labelLarge)
        Slider(value = settings.fixationMs.toFloat(), onValueChange = { vm.setFixationMs(it.toInt()) }, valueRange = FixationPreset.MIN_FIXATION_MS.toFloat()..FixationPreset.MAX_FIXATION_MS.toFloat())
        Text("По умолчанию 250 мс. Больше — строже к фиксации.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(100, 250, 500, 800).forEach { ms -> FilterChip(selected = settings.fixationMs == ms, onClick = { vm.setFixationMs(ms) }, label = { Text(ms.toString()) }) }
        }
        if (settings.fixationMs != FixationPreset.DEFAULT_FIXATION_MS) {
            Text("700–800 мс — примерно как у судьи.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(10.dp))
        Text("Фиксация на груди: ${settings.chestFixationMs} мс", style = MaterialTheme.typography.labelLarge)
        Slider(value = settings.chestFixationMs.toFloat(), onValueChange = { vm.setChestFixationMs(it.toInt()) }, valueRange = FixationPreset.MIN_CHEST_FIXATION_MS.toFloat()..FixationPreset.MAX_CHEST_FIXATION_MS.toFloat())
        Text("Для длинного цикла: сколько держать гири в стойке перед следующим подъёмом. По умолчанию 100 мс.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Text("Угол в локте при фиксации: ${settings.elbowAngleDeg}°", style = MaterialTheme.typography.labelLarge)
        Slider(value = settings.elbowAngleDeg.toFloat(), onValueChange = { vm.setElbowAngleDeg(it.toInt()) }, valueRange = FixationPreset.MIN_ELBOW_ANGLE_DEG.toFloat()..FixationPreset.MAX_ELBOW_ANGLE_DEG.toFloat())
        Text("180° — рука полностью прямая. По умолчанию 138°.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Показывать скелет", style = MaterialTheme.typography.bodyMedium)
                Text("Линии позы поверх видео во время счёта.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = settings.showSkeleton, onCheckedChange = { vm.setShowSkeleton(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Звук на повтор", style = MaterialTheme.typography.bodyMedium)
                Text("Короткий сигнал, когда повтор засчитан.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = settings.repSound, onCheckedChange = { vm.setRepSound(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Вибрация на повтор", style = MaterialTheme.typography.bodyMedium)
                Text("Короткая вибрация, когда повтор засчитан.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = settings.repVibration, onCheckedChange = { vm.setRepVibration(it) })
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = {
            if (CountdownSignal.play(context)) vm.showInfo("Сигнал воспроизведён") else vm.showInfo("Устройство в беззвучном режиме — звук не включён")
        }, modifier = Modifier.fillMaxWidth()) { Text("Проверить звук сигнала") }
        Spacer(Modifier.height(10.dp))
        if (onOpenCameraCount != null) {
            OutlinedButton(onClick = onOpenCameraCount) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Открыть счётчик")
            }
        }
    }
}

@Composable
private fun BackupCard(
    backupState: ru.petproject.giribro.data.BackupState,
    backupBusy: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onPassword: () -> Unit,
    onAutoToggle: (Boolean) -> Unit,
    onAutoNow: () -> Unit,
    onChangeFolder: () -> Unit
) {
    SettingsCard("Резервная копия") {
        Text("Сохраните тренировки, замеры тела, профиль и настройки в JSON-файл или восстановите их из копии.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onExport, enabled = !backupBusy, modifier = Modifier.weight(1f)) { Text(if (backupBusy) "Подождите…" else "Сохранить копию") }
            OutlinedButton(onClick = onImport, enabled = !backupBusy, modifier = Modifier.weight(1f)) { Text("Восстановить") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Восстановление заменит текущий дневник, замеры, профиль и настройки данными из файла.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Пароль на файл", style = MaterialTheme.typography.bodyLarge)
                Text(if (backupState.passwordEnabled) "Включён: новые копии шифруются AES-GCM." else "Выключен: копии сохраняются как обычный JSON.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onPassword, enabled = !backupBusy) { Text(if (backupState.passwordEnabled) "Изменить" else "Задать") }
        }
        Text("Пароль хранится на устройстве в защищённом виде, чтобы автокопия работала без ввода каждый раз. Для импорта на другом устройстве его нужно помнить: восстановить забытый пароль нельзя.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Автокопия", style = MaterialTheme.typography.bodyLarge)
                Text(if (backupState.autoBackupEnabled) "Папка: ${backupState.folderName ?: "выбрана"}" else "Раз в неделю в выбранную папку.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = backupState.autoBackupEnabled, onCheckedChange = onAutoToggle)
        }
        if (backupState.autoBackupEnabled) {
            val lastBackup = formatBackupDate(backupState.lastBackupAt)
            Text(if (lastBackup != null) "Последняя копия: $lastBackup" else "Копия ещё не создавалась", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAutoNow, enabled = !backupBusy) { Text(if (backupBusy) "Сохраняем…" else "Копия сейчас") }
                OutlinedButton(onClick = onChangeFolder, enabled = !backupBusy) { Text("Сменить папку") }
            }
        } else {
            OutlinedButton(onClick = onChangeFolder, enabled = !backupBusy) { Text("Выбрать папку") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Напоминание придёт, если последняя копия старше 30 дней.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AboutCard() {
    SettingsCard("О приложении") {
        Text("ГириБро · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("Гиревой дневник: тоннаж, подъёмы, серия, интервальный таймер, вес и замеры тела, статистика, нормативы ЕВСК, календарь ВФГС и фото-карточки тренировок. Данные хранятся локально на устройстве.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Чего пока нет: облачной синхронизации, ленты товарищей, импорта из Polar/GPX и генератора программ. Это следующий этап.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ContactCard(openExternal: (Intent, String, String?) -> Unit, logsLauncher: androidx.activity.result.ActivityResultLauncher<String>, context: android.content.Context, vm: AppViewModel) {
    SettingsCard("Связь с автором") {
        Text("E-mail", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(AuthorContacts.EMAIL, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { openExternal(AuthorContacts.emailIntent(), "Не удалось открыть почтовый клиент", null) })
        Spacer(Modifier.height(8.dp))
        Text("Telegram", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("@Vany_Solncev", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { openExternal(AuthorContacts.telegramIntent(), "Не удалось открыть Telegram", null) })
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        OutlinedButton(onClick = {
            runCatching { LogSharing.sendLogsIntent(context) }
                .onSuccess { intent -> openExternal(intent, "Не удалось открыть почтовый клиент", "Письмо подготовлено — отправьте его в почтовом клиенте") }
                .onFailure { error -> AppLog.e("Settings", "Не удалось подготовить логи", error); vm.showError("Не удалось подготовить логи") }
        }, modifier = Modifier.fillMaxWidth()) { Text("Отправить логи") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { logsLauncher.launch(LogSharing.suggestedFileName()) }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить логи в файл") }
        Spacer(Modifier.height(6.dp))
        Text("Логи содержат только технические сведения: версию приложения, модель устройства и сообщения об ошибках. Личные пути и адреса файлов перед отправкой вырезаются, данные дневника и заметки не попадают в архив. Письмо открывается в вашем почтовом клиенте — приложение не отправляет его самостоятельно.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DocumentsCard(onShowPrivacy: () -> Unit) {
    SettingsCard("Документы") {
        TextButton(onClick = onShowPrivacy, modifier = Modifier.fillMaxWidth()) { Text("Политика конфиденциальности") }
    }
}

private fun parseQuickValues(raw: String): List<Int> = raw
    .split(',', ';', '\n', ' ')
    .mapNotNull { it.trim().toIntOrNull() }

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            SectionTitle(title)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun BackupPasswordDialog(hasPassword: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit, onRemove: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasPassword) "Изменить пароль" else "Задать пароль") },
        text = {
            Column {
                Text("Новые резервные копии будут шифроваться этим паролем. Старые файлы останутся как были.")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = password, onValueChange = { password = it; error = null }, label = { Text("Пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = repeated, onValueChange = { repeated = it; error = null }, label = { Text("Повторите пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = error != null, supportingText = { error?.let { Text(it) } })
                Spacer(Modifier.height(6.dp))
                Text("Не короче 6 символов. Забытый пароль восстановить нельзя.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hasPassword) { TextButton(onClick = onRemove) { Text("Убрать пароль") } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    password.length < 6 -> error = "Пароль должен быть не короче 6 символов."
                    password != repeated -> error = "Пароли не совпадают."
                    else -> onSave(password)
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

private fun formatBackupDate(at: Long): String? = at.takeIf { it > 0L }?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().ruDayMonth()
}
