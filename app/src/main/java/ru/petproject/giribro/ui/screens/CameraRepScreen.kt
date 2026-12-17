package ru.petproject.giribro.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import ru.petproject.giribro.vision.HudVideoRecorder
import androidx.camera.view.PreviewView
import androidx.documentfile.provider.DocumentFile
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.petproject.giribro.GiriBroApp
import ru.petproject.giribro.data.CounterGoal
import ru.petproject.giribro.data.CounterTimerFormat
import ru.petproject.giribro.data.SetCaptureMode
import ru.petproject.giribro.data.asTonnage
import ru.petproject.giribro.logging.AppLog
import ru.petproject.giribro.util.formatClockPadded
import ru.petproject.giribro.vision.FixationPreset
import ru.petproject.giribro.vision.PoseFrame
import ru.petproject.giribro.vision.PoseIndex
import ru.petproject.giribro.vision.RepExercise
import ru.petproject.giribro.vision.Side
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

private const val TAG = "GiriBroCAM"

@Composable
fun CameraRepScreen(
    onBack: () -> Unit,
    initialExercise: RepExercise? = null,
    initialCaptureMode: SetCaptureMode = SetCaptureMode.NONE,
    initialDurationSec: Int = 0,
    showTonnage: Boolean = true
) {
    val vm: CameraRepViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settingsRepository = remember(context.applicationContext) {
        (context.applicationContext as GiriBroApp).settings
    }

    var videoFolderUri by remember {
        mutableStateOf(
            settingsRepository.videoFolderUri?.let { stored ->
                runCatching { Uri.parse(stored) }.getOrNull()
            }
        )
    }
    var isRecording by remember { mutableStateOf(false) }
    var activeRecording by remember { mutableStateOf<HudVideoRecorder?>(null) }
    var videoStatus by remember { mutableStateOf<String?>(null) }
    var cameraReady by remember { mutableStateOf(false) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val currentRecording = rememberUpdatedState(activeRecording)
    val currentState = rememberUpdatedState(state)

        val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            settingsRepository.videoFolderUri = uri.toString()
            videoFolderUri = uri
            videoStatus = "Папка для видео выбрана"
        }.onFailure { error ->
            AppLog.e(TAG, "Не удалось сохранить папку для видео", error)
            videoStatus = "Не удалось выбрать папку: ${error.message.orEmpty()}"
        }
    }

    fun startVideoRecording() {
        if (isRecording || activeRecording != null) return
        val folder = videoFolderUri
        if (folder == null) {
            videoStatus = "Сначала выберите папку для видео"
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "GiriBro_${state.exercise.name}_$stamp.mp4"
        val document = runCatching {
            DocumentFile.fromTreeUri(context, folder)?.createFile("video/mp4", fileName)
        }.onFailure { error ->
            AppLog.e(TAG, "Не удалось создать файл видео", error)
        }.getOrNull()
        if (document == null) {
            videoStatus = "Не удалось создать файл в выбранной папке"
            return
        }
        val descriptor: ParcelFileDescriptor = runCatching {
            context.contentResolver.openFileDescriptor(document.uri, "w")
        }.getOrNull() ?: run {
            videoStatus = "Нет доступа к файлу видео"
            return
        }
        try {
            val recorder = HudVideoRecorder(descriptor)
            activeRecording = recorder
            isRecording = true
            videoStatus = null
            vm.setFrameRecorder { bitmap ->
                val s = currentState.value
                val hud = HudVideoRecorder.HudState(
                    total = s.total,
                    elapsedSec = s.elapsedSec,
                    rpm = s.rpm,
                    status = hudStatusLabel(s),
                    statusColor = hudStatusColor(s),
                    fixationProgress = s.fixationProgress,
                    showFixation = s.fixationProgress > 0f
                )
                currentRecording.value?.writeFrame(bitmap, hud)
            }
        } catch (error: Throwable) {
            runCatching { descriptor.close() }
            vm.setFrameRecorder(null)
            activeRecording = null
            isRecording = false
            AppLog.e(TAG, "Не удалось начать запись видео", error)
            videoStatus = "Не удалось начать запись: ${error.message.orEmpty()}"
        }
    }

    fun stopVideoRecording() {
        val recording = activeRecording ?: return
        activeRecording = null
        vm.setFrameRecorder(null)
        isRecording = false
        val mainExecutor = ContextCompat.getMainExecutor(context)
        Thread({
            runCatching { recording.stop() }
            val err = recording.lastError
            mainExecutor.execute {
                videoStatus = if (err != null) "Ошибка записи видео: $err" else "Видео сохранено"
            }
        }, "giribro-rec-stop").start()
    }

    LaunchedEffect(cameraReady, state.running, state.captureMode) {
        if (!cameraReady) return@LaunchedEffect
        if (state.captureMode == SetCaptureMode.RECORD && state.running) {
            startVideoRecording()
        } else if (state.captureMode == SetCaptureMode.RECORD && !state.running && activeRecording != null) {
            stopVideoRecording()
        } else if (state.captureMode != SetCaptureMode.RECORD && activeRecording != null) {
            stopVideoRecording()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.setFrameRecorder(null)
            currentRecording.value?.let { rec ->
                Thread({ runCatching { rec.stop() } }, "giribro-rec-dispose").start()
            }
        }
    }

    LaunchedEffect(initialExercise) {
        if (initialExercise != null) vm.setExercise(initialExercise)
    }

    LaunchedEffect(Unit) {
        val s = settingsRepository.state.value
        vm.applyCounterSettings(s.fixationMs, s.chestFixationMs, s.elbowAngleDeg, s.showSkeleton)
    }

    LaunchedEffect(initialCaptureMode, initialDurationSec) {
        if (initialCaptureMode != SetCaptureMode.NONE) {
            vm.startSet(initialCaptureMode, initialDurationSec)
        }
    }

    // Подход, открытый из таймера, после завершения возвращает к таймеру —
    // пользователь сразу видит следующий отрезок тренировки.
    var autoSetWasRunning by remember { mutableStateOf(false) }
    LaunchedEffect(state.running) {
        if (initialCaptureMode == SetCaptureMode.NONE) return@LaunchedEffect
        if (state.running) {
            autoSetWasRunning = true
        } else if (autoSetWasRunning) {
            autoSetWasRunning = false
            onBack()
        }
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showRationale by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        showRationale = !granted
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Подход из таймера: камера занимает весь экран, а счёт и время этапа
    // показываются поверх видео внизу. Настройки остаются доступны только
    // в обычном режиме счётчика.
    if (initialCaptureMode != SetCaptureMode.NONE ||
        (state.running && state.captureMode != SetCaptureMode.NONE)
    ) {
        FullScreenCameraRep(
            state = state,
            vm = vm,
            hasPermission = hasPermission,
            showRationale = showRationale,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onCameraReady = { cameraReady = it },
            onBack = { if (initialCaptureMode != SetCaptureMode.NONE) onBack() else vm.stop() }
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            CounterSetupCard(
                state = state,
                vm = vm,
                onBack = onBack,
                onStart = { vm.start() },
                showTonnage = showTonnage,
                videoContent = {
                    if (state.captureMode == SetCaptureMode.RECORD) {
                        Spacer(Modifier.height(8.dp))
                        VideoCard(
                            folderUri = videoFolderUri,
                            isRecording = isRecording,
                            status = videoStatus,
                            onPickFolder = { folderPicker.launch(null) },
                            onToggleRecording = {
                                if (isRecording) stopVideoRecording() else startVideoRecording()
                            }
                        )
                    }
                }
            )
        }

        item {
            CameraCard(
                state = state,
                hasPermission = hasPermission,
                showRationale = showRationale,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onCameraReady = { cameraReady = it },
                vm = vm
            )
        }

        item {
            AdvancedCounterCard(
                state = state,
                vm = vm,
                expanded = showAdvanced,
                onToggle = { showAdvanced = !showAdvanced }
            )
        }

        item {
            FixationCard(state = state)
        }

        if (state.exercise == RepExercise.SNATCH) {
            item {
                Text(
                    text = "Левая ${state.left} · правая ${state.right}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.error != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "Камера-счётчик недоступен",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            state.error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        TextButton(onClick = { vm.clearError() }) {
                            Text("Скрыть")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = if (state.captureMode == SetCaptureMode.RECORD) {
                    "Счёт тренировочный и не заменяет судью. Видео сохраняется только " +
                        "в выбранную вами папку и никуда не отправляется."
                } else {
                    "Счёт тренировочный и не заменяет судью. Видео не записывается " +
                        "и не отправляется: кадры обрабатываются на устройстве."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Один пронумерованный шаг настройки подхода. */
@Composable
private fun SetupStep(
    number: Int,
    title: String,
    content: @Composable () -> Unit
) {
    Row(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun NumberStepper(
    label: String,
    value: Int,
    onDec: () -> Unit,
    onInc: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onDec,
                modifier = Modifier.size(40.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text("−") }
            Text(
                value.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 48.dp)
            )
            OutlinedButton(
                onClick = onInc,
                modifier = Modifier.size(40.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text("+") }
        }
    }
}

/**
 * Экран вкладки «Счётчик». Шаги идут строго в заданном порядке:
 * цель → значение цели → упражнение → вес → счёт/видео → формат → старт.
 */
@Composable
private fun CounterSetupCard(
    state: CameraRepUiState,
    vm: CameraRepViewModel,
    onBack: () -> Unit,
    onStart: () -> Unit,
    showTonnage: Boolean = true,
    videoContent: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "СЧЁТЧИК",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 2.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Настройте подход и нажмите «Старт»",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SetupStep(1, "Цель") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CounterGoal.entries.forEach { goal ->
                        FilterChip(
                            selected = state.goal == goal,
                            onClick = { vm.setGoal(goal) },
                            label = { Text(goal.label) }
                        )
                    }
                }
            }

            SetupStep(
                2,
                if (state.goal == CounterGoal.TIME) "Время (мин:сек)" else "Количество повторов"
            ) {
                if (state.goal == CounterGoal.TIME) {
                    Text(
                        text = formatClockPadded(state.goalTimeSec),
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 48.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberStepper(
                            label = "Минуты",
                            value = state.goalTimeSec / 60,
                            onDec = { vm.setGoalTimeSec(state.goalTimeSec - 60) },
                            onInc = { vm.setGoalTimeSec(state.goalTimeSec + 60) },
                            modifier = Modifier.weight(1f)
                        )
                        NumberStepper(
                            label = "Секунды",
                            value = state.goalTimeSec % 60,
                            onDec = { vm.setGoalTimeSec(state.goalTimeSec - 5) },
                            onInc = { vm.setGoalTimeSec(state.goalTimeSec + 5) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(60, 120, 240).forEach { seconds ->
                            FilterChip(
                                selected = state.goalTimeSec == seconds,
                                onClick = { vm.setGoalTimeSec(seconds) },
                                label = { Text(formatClockPadded(seconds)) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = state.goalReps.toString(),
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 48.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberStepper(
                            label = "Повторы",
                            value = state.goalReps,
                            onDec = { vm.setGoalReps(state.goalReps - 1) },
                            onInc = { vm.setGoalReps(state.goalReps + 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 20, 30, 50).forEach { reps ->
                            FilterChip(
                                selected = state.goalReps == reps,
                                onClick = { vm.setGoalReps(reps) },
                                label = { Text(reps.toString()) }
                            )
                        }
                    }
                }
            }

            SetupStep(3, "Упражнение") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RepExercise.entries.forEach { exercise ->
                        FilterChip(
                            selected = state.exercise == exercise,
                            onClick = { vm.setExercise(exercise) },
                            label = { Text(exercise.short) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (state.exercise) {
                        RepExercise.JERK ->
                            "Толчок: как ДЦ — короткое подтверждение замка без сброса в вис."

                        RepExercise.LONG_CYCLE ->
                            "ДЦ: замок → сброс в вис → заброс на грудь. Следующий повтор " +
                                "считается только после виса."

                        RepExercise.SNATCH ->
                            "Рывок: руки поочерёдно. Пока одна вверху, вторая не считается."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SetupStep(4, "Вес гири") {
                Text(
                    text = "${state.weightKg} кг",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberStepper(
                        label = "Килограммы",
                        value = state.weightKg,
                        onDec = { vm.setWeightKg(state.weightKg - 1) },
                        onInc = { vm.setWeightKg(state.weightKg + 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(16, 24, 32).forEach { weight ->
                        FilterChip(
                            selected = state.weightKg == weight,
                            onClick = { vm.setWeightKg(weight) },
                            label = { Text("$weight кг") }
                        )
                    }
                }
            }

            SetupStep(5, "Подход") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.captureMode == SetCaptureMode.COUNT,
                        onClick = { vm.setCaptureMode(SetCaptureMode.COUNT) },
                        label = { Text("Счёт") }
                    )
                    FilterChip(
                        selected = state.captureMode == SetCaptureMode.RECORD,
                        onClick = { vm.setCaptureMode(SetCaptureMode.RECORD) },
                        label = { Text("Запись видео") }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (state.captureMode == SetCaptureMode.RECORD) {
                        "Видео сохраняется только в выбранную вами папку."
                    } else {
                        "Камера на весь экран, видео не записывается."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                videoContent()
            }

            SetupStep(6, "Формат таймера") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CounterTimerFormat.entries.forEach { format ->
                        FilterChip(
                            selected = state.timerFormat == format,
                            onClick = { vm.setTimerFormat(format) },
                            label = { Text(format.label) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (state.timerFormat == CounterTimerFormat.STOPWATCH) {
                        "Время идёт вверх."
                    } else if (state.goal == CounterGoal.REPS) {
                        "Показываем, сколько повторов осталось."
                    } else {
                        "Время идёт вниз до нуля."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SetupStep(7, "Запуск") {
                if (state.finished || (!state.running && state.total > 0)) {
                    ResultSummary(state = state, showTonnage = showTonnage)
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = { if (state.running) vm.stop() else onStart() },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(
                        if (state.running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.running) "Стоп" else "Старт", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.removeRep() },
                        modifier = Modifier.weight(1f)
                    ) { Text("−1") }
                    OutlinedButton(
                        onClick = { vm.addRep() },
                        modifier = Modifier.weight(1f)
                    ) { Text("+1") }
                    OutlinedButton(
                        onClick = { vm.reset() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Сброс") }
                }
            }
        }
    }
}

@Composable
private fun ResultSummary(state: CameraRepUiState, showTonnage: Boolean = true) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                if (state.finished) "Цель достигнута" else "Итог подхода",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                SummaryValue("Повторы", state.total.toString())
                SummaryValue("Время", formatClockPadded(state.elapsedSec))
                if (showTonnage) SummaryValue("Объём", state.volumeKg.asTonnage())
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                SummaryValue("Темп", "${state.rpm} RPM")
                SummaryValue("Короткие фиксации", state.shortFixations.toString())
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                SummaryValue("Потери позы", state.poseLosses.toString())
                SummaryValue("Ручные правки", state.manualCorrections.toString())
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Счёт тренировочный: оценки качества помогают понять, где распознавание было неуверенным.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { shareResult(context, state, showTonnage) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Поделиться результатом")
            }
        }
    }
}

/** Текст итога подхода для «Поделиться»: без ссылок и отправки на сервер. */
private fun shareResult(context: android.content.Context, state: CameraRepUiState, showTonnage: Boolean = true) {
    val summary = buildString {
        appendLine("GiriBro · ${state.exercise.label}")
        appendLine("Повторы: ${state.total}")
        appendLine("Время: ${formatClockPadded(state.elapsedSec)}")
        appendLine("Темп: ${state.rpm} RPM")
        if (showTonnage) appendLine("Объём: ${state.volumeKg.asTonnage()}")
        append("Вес: ${state.weightKg} кг")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, summary)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Поделиться результатом"))
    }
}

@Composable
private fun SummaryValue(label: String, value: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
        )
    }
}

/** Второстепенные настройки: порог фиксации и метроном. */
@Composable
private fun AdvancedCounterCard(
    state: CameraRepUiState,
    vm: CameraRepViewModel,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            TextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (expanded) "Скрыть дополнительные настройки"
                    else "Дополнительные настройки",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Start
                )
                Text(if (expanded) "−" else "+")
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Text("Порог фиксации: ${state.fixationMs} мс", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.fixationMs.toFloat(),
                    onValueChange = {
                        vm.applyCounterSettings(it.toInt(), state.chestFixationMs, state.elbowAngleDeg, state.showSkeleton)
                    },
                    valueRange = FixationPreset.MIN_FIXATION_MS.toFloat()..FixationPreset.MAX_FIXATION_MS.toFloat()
                )
                if (state.fixationMs in FixationPreset.JUDGE_HINT_MS_MIN..FixationPreset.JUDGE_HINT_MS_MAX) {
                    Text(
                        "700–800 мс — примерно как у судьи",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 250, 500, 800).forEach { ms ->
                        FilterChip(
                            selected = state.fixationMs == ms,
                            onClick = {
                                vm.applyCounterSettings(
                                    ms,
                                    state.chestFixationMs,
                                    state.elbowAngleDeg,
                                    state.showSkeleton
                                )
                            },
                            label = { Text(ms.toString()) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("Фиксация на груди: ${state.chestFixationMs} мс", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.chestFixationMs.toFloat(),
                    onValueChange = {
                        vm.applyCounterSettings(state.fixationMs, it.toInt(), state.elbowAngleDeg, state.showSkeleton)
                    },
                    valueRange = FixationPreset.MIN_CHEST_FIXATION_MS.toFloat()..FixationPreset.MAX_CHEST_FIXATION_MS.toFloat()
                )
                Spacer(Modifier.height(4.dp))
                Text("Угол в локте: ${state.elbowAngleDeg}°", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.elbowAngleDeg.toFloat(),
                    onValueChange = {
                        vm.applyCounterSettings(state.fixationMs, state.chestFixationMs, it.toInt(), state.showSkeleton)
                    },
                    valueRange = FixationPreset.MIN_ELBOW_ANGLE_DEG.toFloat()..FixationPreset.MAX_ELBOW_ANGLE_DEG.toFloat()
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Звук на повтор", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Короткий сигнал, когда повтор засчитан",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.repSound,
                        onCheckedChange = { vm.setRepSound(it) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Вибрация на повтор", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Короткая вибрация, когда повтор засчитан",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.repVibration,
                        onCheckedChange = { vm.setRepVibration(it) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Темп", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${state.tempoRpm} rpm — частота метронома",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { vm.setTempo(state.tempoRpm - 1) }) { Text("−") }
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(onClick = { vm.setTempo(state.tempoRpm + 1) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Аудио-метроном", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Звук на каждом ударе темпа",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.audioMetronome,
                        onCheckedChange = { vm.setAudioMetronome(it) }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Визуальный метроном", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Вспышка на каждом ударе темпа",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.visualMetronome && state.beat) {
                            Text("●", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Switch(
                        checked = state.visualMetronome,
                        onCheckedChange = { vm.setVisualMetronome(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraCard(
    state: CameraRepUiState,
    hasPermission: Boolean,
    showRationale: Boolean,
    onRequestPermission: () -> Unit,
    onCameraReady: (Boolean) -> Unit,
    vm: CameraRepViewModel,
    fullScreen: Boolean = false,
    showFixationBar: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val previewView = remember(fullScreen) {
        PreviewView(context).apply {
            // FULL_CENTER заполняет весь экран, обрезая края картинки.
            scaleType = if (fullScreen) {
                PreviewView.ScaleType.FILL_CENTER
            } else {
                PreviewView.ScaleType.FIT_CENTER
            }
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val analyzer = remember(hasPermission) {
        if (hasPermission) vm.poseAnalyzer() else null
    }

    LaunchedEffect(hasPermission, analyzer, state.captureMode) {
        if (!hasPermission || analyzer == null) {
            onCameraReady(false)
            return@LaunchedEffect
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder()
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(640, 480),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                    )
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis
                )
                cameraError = null
                onCameraReady(true)
            } catch (error: Throwable) {
                onCameraReady(false)
                AppLog.e(TAG, "Не удалось открыть камеру", error)
                cameraError = buildString {
                    append("Не удалось открыть камеру: ").append(error.javaClass.name)
                    error.message?.let { append(": ").append(it) }
                    error.cause?.let { append("\n← ").append(it.javaClass.name) }
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            onCameraReady(false)
            analysisExecutor.shutdown()
        }
    }

    val borderColor = MaterialTheme.colorScheme.primary
    val wristColor = MaterialTheme.colorScheme.primary
    val boneColor = Color.White.copy(alpha = 0.75f)
    val lineWidth = with(density) { 2.dp.toPx() }
    val jointRadius = with(density) { 3.5.dp.toPx() }
    val wristRadius = with(density) { 6.dp.toPx() }
    val captureMode = state.captureMode
    val previewHeight = if (!fullScreen && captureMode != SetCaptureMode.NONE) {
        (LocalConfiguration.current.screenHeightDp * 0.62f).dp
    } else {
        null
    }

    val previewModifier = if (fullScreen) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .fillMaxWidth()
            .then(
                if (previewHeight != null) Modifier.height(previewHeight)
                else Modifier.aspectRatio(3f / 4f)
            )
    }

    Box(
        previewModifier
            .clip(RoundedCornerShape(if (fullScreen) 0.dp else 24.dp))
            .background(Color.Black)
    ) {
        if (hasPermission) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
            if (state.showSkeleton) {
                PoseOverlay(
                    frame = state.frame,
                    mirrored = true,
                    boneColor = boneColor,
                    jointColor = borderColor,
                    wristColor = wristColor,
                    lineWidth = lineWidth,
                    jointRadius = jointRadius,
                    wristRadius = wristRadius,
                    activeSides = state.activeSides,
                    modifier = Modifier.fillMaxSize()
                )
            }

            CounterBadge(
                state = state,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp)
            )
            StatusBadge(
                state = state,
                cameraError = cameraError,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
            )
            if (showFixationBar && state.fixationProgress > 0f) {
                LinearProgressIndicator(
                    progress = { state.fixationProgress },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp),
                    color = wristColor,
                    trackColor = Color.White.copy(alpha = 0.18f)
                )
            }
        } else {
            PermissionCard(
                showRationale = showRationale,
                captureMode = captureMode,
                onRequestPermission = onRequestPermission,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            )
        }
    }
}

/**
 * Полноэкранный режим подхода из таймера: видео на весь экран, счёт и время
 * этапа — в нижнем оверлее поверх картинки.
 */
private fun hudStatusLabel(s: CameraRepUiState): String = when {
    s.error != null -> "Ошибка"
    !s.tracking -> "Нет позы"
    s.running -> "Счёт"
    else -> "Пауза"
}

private fun hudStatusColor(s: CameraRepUiState): Int = when {
    s.error != null -> android.graphics.Color.rgb(255, 107, 107)
    !s.tracking -> android.graphics.Color.rgb(255, 196, 107)
    s.running -> android.graphics.Color.rgb(201, 242, 74)
    else -> android.graphics.Color.rgb(156, 204, 101)
}

@Composable
private fun FullScreenCameraRep(
    state: CameraRepUiState,
    vm: CameraRepViewModel,
    hasPermission: Boolean,
    showRationale: Boolean,
    onRequestPermission: () -> Unit,
    onCameraReady: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraCard(
            state = state,
            hasPermission = hasPermission,
            showRationale = showRationale,
            onRequestPermission = onRequestPermission,
            onCameraReady = onCameraReady,
            vm = vm,
            fullScreen = true,
            showFixationBar = false
        )

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Назад к таймеру",
                tint = Color.White
            )
        }

        // Ручная коррекция остаётся доступной, но не закрывает счёт вверху слева.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 72.dp, end = 12.dp),
            horizontalAlignment = Alignment.End
        ) {
            OutlinedButton(
                onClick = { vm.removeRep() },
                modifier = Modifier.height(40.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("−1") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.addRep() },
                modifier = Modifier.height(40.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) { Text("+1") }
        }

        // Внизу поверх видео — только время этапа и индикатор фиксации.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))
                    )
                )
                .padding(start = 24.dp, end = 24.dp, top = 64.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val timeText = if (state.displayAsTime) {
                formatClockPadded(state.displayValue)
            } else {
                state.displayValue.toString()
            }
            Text(
                text = timeText,
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 96.sp),
                color = when {
                    state.finished -> Color(0xFFC9F24A)
                    state.goal == CounterGoal.TIME &&
                        state.timerFormat == CounterTimerFormat.COUNTDOWN &&
                        state.displayValue in 1..5 -> Color(0xFFFFC857)

                    else -> Color.White
                },
                fontWeight = FontWeight.Bold
            )
            if (state.fixationProgress > 0f) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { state.fixationProgress },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    color = Color(0xFFC9F24A),
                    trackColor = Color.White.copy(alpha = 0.2f)
                )
            }
        }

        if (state.error != null) {
            Text(
                text = state.error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(16.dp)
            )
        }
    }
}

@Composable
private fun VideoCard(
    folderUri: Uri?,
    isRecording: Boolean,
    status: String?,
    onPickFolder: () -> Unit,
    onToggleRecording: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Видео подхода", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (folderUri == null) {
                    "Папка для видео не выбрана"
                } else {
                    "Папка для видео выбрана"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (status != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.startsWith("Не удалось")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                    Text("Папка")
                }
                Button(
                    onClick = onToggleRecording,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                ) {
                    Text(if (isRecording) "Стоп" else "Запись")
                }
            }
        }
    }
}

@Composable
private fun CounterBadge(state: CameraRepUiState, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = state.total.toString(),
            fontSize = 54.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )
        Text(
            text = "повторов",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.75f)
        )
        Text(
            text = "${state.elapsedSec / 60}:${(state.elapsedSec % 60).toString().padStart(2, '0')}" +
                " · ${state.rpm} rpm",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun StatusBadge(
    state: CameraRepUiState,
    cameraError: String?,
    modifier: Modifier = Modifier
) {
    val (text, color) = when {
        cameraError != null -> "Камера недоступна" to MaterialTheme.colorScheme.error
        !state.tracking -> "Нет позы" to Color(0xFFFFC46B)
        state.running -> "Идёт счёт" to MaterialTheme.colorScheme.primary
        else -> "Поза найдена" to Color(0xFF9CCC65)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = Color.Black,
        modifier = modifier
            .background(color, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun PermissionCard(
    showRationale: Boolean,
    captureMode: SetCaptureMode,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Outlined.PhotoCamera,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Нужна камера",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = buildString {
                    if (showRationale) {
                        append("Без доступа к камере счётчик не работает. Разрешите камеру ")
                        append("в настройках приложения. ")
                    } else {
                        append("Камера нужна, чтобы считать повторы по скелету. ")
                    }
                    if (captureMode == SetCaptureMode.RECORD) {
                        append("Видео сохраняется только в выбранную вами папку.")
                    } else {
                        append("Видео не записывается и не отправляется.")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRequestPermission) {
                Text(if (showRationale) "Открыть доступ" else "Разрешить камеру")
            }
        }
    }
}

@Composable
private fun FixationCard(state: CameraRepUiState) {
    val progress = state.fixationProgress
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Фиксация", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (state.fixationProgress > 0f) {
                        "${(state.fixationProgress * state.fixationSec).coerceAtMost(state.fixationSec)
                            .let { "%.1f".format(it) }} / ${state.fixationSec} с"
                    } else {
                        "ждём полный замок"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            if (state.shortFixations > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Коротких фиксаций: ${state.shortFixations} — в счёт не вошли",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun PoseOverlay(
    frame: PoseFrame?,
    mirrored: Boolean,
    boneColor: Color,
    jointColor: Color,
    wristColor: Color,
    lineWidth: Float,
    jointRadius: Float,
    wristRadius: Float,
    activeSides: Set<Side>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        if (frame == null || frame.landmarks.size < PoseFrame.LANDMARK_COUNT) return@Canvas
        val sourceWidth = frame.imageWidth.toFloat()
        val sourceHeight = frame.imageHeight.toFloat()
        if (sourceWidth <= 0f || sourceHeight <= 0f) return@Canvas

        val scale = min(size.width / sourceWidth, size.height / sourceHeight)
        val drawWidth = sourceWidth * scale
        val drawHeight = sourceHeight * scale
        val offsetX = (size.width - drawWidth) / 2f
        val offsetY = (size.height - drawHeight) / 2f

        fun map(index: Int): Offset? {
            val landmark = frame.landmarks.getOrNull(index) ?: return null
            val x = if (mirrored) 1f - landmark.x else landmark.x
            return Offset(offsetX + x * drawWidth, offsetY + landmark.y * drawHeight)
        }

        val connections = listOf(
            PoseIndex.LEFT_SHOULDER to PoseIndex.RIGHT_SHOULDER,
            PoseIndex.LEFT_SHOULDER to PoseIndex.LEFT_ELBOW,
            PoseIndex.LEFT_ELBOW to PoseIndex.LEFT_WRIST,
            PoseIndex.RIGHT_SHOULDER to PoseIndex.RIGHT_ELBOW,
            PoseIndex.RIGHT_ELBOW to PoseIndex.RIGHT_WRIST,
            PoseIndex.LEFT_SHOULDER to PoseIndex.LEFT_HIP,
            PoseIndex.RIGHT_SHOULDER to PoseIndex.RIGHT_HIP,
            PoseIndex.LEFT_HIP to PoseIndex.RIGHT_HIP,
            PoseIndex.LEFT_HIP to PoseIndex.LEFT_KNEE,
            PoseIndex.LEFT_KNEE to PoseIndex.LEFT_ANKLE,
            PoseIndex.RIGHT_HIP to PoseIndex.RIGHT_KNEE,
            PoseIndex.RIGHT_KNEE to PoseIndex.RIGHT_ANKLE
        )
        connections.forEach { (from, to) ->
            val a = map(from) ?: return@forEach
            val b = map(to) ?: return@forEach
            drawLine(boneColor, a, b, strokeWidth = lineWidth, cap = StrokeCap.Round)
        }

        val leftActive = Side.LEFT in activeSides || Side.BOTH in activeSides
        val rightActive = Side.RIGHT in activeSides || Side.BOTH in activeSides
        val joints = listOf(
            PoseIndex.NOSE,
            PoseIndex.LEFT_SHOULDER,
            PoseIndex.RIGHT_SHOULDER,
            PoseIndex.LEFT_ELBOW,
            PoseIndex.RIGHT_ELBOW,
            PoseIndex.LEFT_HIP,
            PoseIndex.RIGHT_HIP,
            PoseIndex.LEFT_KNEE,
            PoseIndex.RIGHT_KNEE,
            PoseIndex.LEFT_ANKLE,
            PoseIndex.RIGHT_ANKLE
        )
        joints.forEach { index ->
            map(index)?.let { drawCircle(jointColor, jointRadius, it) }
        }
        map(PoseIndex.LEFT_WRIST)?.let {
            drawCircle(
                color = if (leftActive) wristColor else Color.White,
                radius = wristRadius,
                center = it
            )
        }
        map(PoseIndex.RIGHT_WRIST)?.let {
            drawCircle(
                color = if (rightActive) wristColor else Color.White,
                radius = wristRadius,
                center = it
            )
        }
    }
}
