package ru.mesh.expressive.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure Kotlin helpers for live voice dictation transcript merging, audio RMS normalization,
 * and timer formatting (unit-testable without Android framework dependencies).
 */
object VoiceDictationHelper {
    private const val MIN_RMS_DB = -2f
    private const val MAX_RMS_DB = 10f

    private val ATTACH_WITHOUT_SPACE_PREFIXES = setOf('.', ',', '!', '?', ':', ';')

    /**
     * Merges an already accumulated dictation buffer with the next finalized or partial segment.
     */
    fun mergeTranscript(accumulated: String, nextSegment: String): String {
        val base = accumulated.trim()
        val segment = nextSegment.trim()
        if (base.isEmpty()) return segment
        if (segment.isEmpty()) return base
        return if (segment.first() in ATTACH_WITHOUT_SPACE_PREFIXES) {
            "$base$segment"
        } else {
            "$base $segment"
        }
    }

    /**
     * Maps Android SpeechRecognizer RMS dB values (typically -2..10 dB) into a clamped 0f..1f level.
     */
    fun normalizeRmsToLevel(rmsDb: Float): Float {
        if (rmsDb.isNaN()) return 0f
        val normalized = (rmsDb - MIN_RMS_DB) / (MAX_RMS_DB - MIN_RMS_DB)
        return normalized.coerceIn(0f, 1f)
    }

    /**
     * Formats elapsed dictation seconds into MM:SS with ASCII digits.
     */
    fun formatDuration(elapsedSeconds: Int): String {
        val safeSeconds = elapsedSeconds.coerceAtLeast(0)
        val minutes = safeSeconds / 60
        val seconds = safeSeconds % 60
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private enum class VoiceDictationPhase {
    REQUESTING_PERMISSION,
    PERMISSION_DENIED,
    PREPARING,
    LISTENING,
    FINALIZING,
    PAUSED,
    ERROR,
}

private const val WAVEFORM_BAR_COUNT = 22
private const val FINALIZE_TIMEOUT_MS = 1200L

@Stable
private class VoiceDictationController(
    context: Context,
) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var needsRecreate: Boolean = false
    private var isDisposed: Boolean = false
    private var activeSessionToken: Int = 0
    private var sessionSettled: Boolean = false
    private var finalizeTimeoutRunnable: Runnable? = null

    var phase by mutableStateOf(VoiceDictationPhase.PREPARING)
        private set
    var accumulatedText by mutableStateOf("")
        private set
    var partialText by mutableStateOf("")
        private set
    var rmsLevel by mutableFloatStateOf(0f)
        private set
    var elapsedSeconds by mutableIntStateOf(0)
        private set
    var statusHint by mutableStateOf<String?>(null)
        private set
    var hasDetectedSpeech by mutableStateOf(false)
        private set

    val combinedText: String
        get() = VoiceDictationHelper.mergeTranscript(accumulatedText, partialText)

    val isActiveListening: Boolean
        get() = phase == VoiceDictationPhase.LISTENING

    val isPreparingOrFinalizing: Boolean
        get() = phase == VoiceDictationPhase.PREPARING || phase == VoiceDictationPhase.FINALIZING

    fun markRequestingPermission() {
        runOnMain {
            if (isDisposed) return@runOnMain
            phase = VoiceDictationPhase.REQUESTING_PERMISSION
            statusHint = null
            rmsLevel = 0f
        }
    }

    fun markPermissionDenied() {
        runOnMain {
            if (isDisposed) return@runOnMain
            phase = VoiceDictationPhase.PERMISSION_DENIED
            statusHint = "Разрешите доступ к микрофону для живой голосовой диктовки"
            rmsLevel = 0f
        }
    }

    fun appendExternalSegment(segment: String) {
        runOnMain {
            if (isDisposed) return@runOnMain
            val merged = VoiceDictationHelper.mergeTranscript(accumulatedText, segment)
            accumulatedText = merged
            partialText = ""
            rmsLevel = 0f
            statusHint = null
            phase = VoiceDictationPhase.PAUSED
        }
    }

    fun incrementElapsedSecond() {
        if (!isDisposed && phase == VoiceDictationPhase.LISTENING) {
            elapsedSeconds += 1
        }
    }

    fun startListening() {
        runOnMain {
            if (isDisposed) return@runOnMain
            if (!hasAudioPermission(appContext)) {
                markPermissionDenied()
                return@runOnMain
            }

            cancelFinalizeTimeout()
            val token = ++activeSessionToken
            sessionSettled = false
            partialText = ""
            rmsLevel = 0f
            statusHint = null
            hasDetectedSpeech = false
            phase = VoiceDictationPhase.PREPARING

            val activeRecognizer = ensureRecognizer()
            if (activeRecognizer == null) {
                phase = VoiceDictationPhase.ERROR
                statusHint = "Сервис распознавания речи недоступен"
                return@runOnMain
            }

            activeRecognizer.setRecognitionListener(createListener(token))

            val ruTag = Locale("ru", "RU").toLanguageTag()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, ruTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, ruTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            }

            runCatching {
                activeRecognizer.startListening(intent)
            }.onFailure { err ->
                sessionSettled = true
                needsRecreate = true
                rmsLevel = 0f
                if (err is SecurityException) {
                    markPermissionDenied()
                } else {
                    phase = VoiceDictationPhase.ERROR
                    statusHint = "Не удалось запустить микрофон — попробуйте ещё раз"
                }
            }
        }
    }

    fun pauseListening() {
        runOnMain {
            if (isDisposed) return@runOnMain
            if (phase != VoiceDictationPhase.LISTENING && phase != VoiceDictationPhase.PREPARING) {
                return@runOnMain
            }
            val token = activeSessionToken
            phase = VoiceDictationPhase.FINALIZING
            rmsLevel = 0f
            runCatching { recognizer?.stopListening() }

            cancelFinalizeTimeout()
            val timeout = Runnable {
                if (!isDisposed && token == activeSessionToken && !sessionSettled) {
                    sessionSettled = true
                    commitPendingPartial()
                    runCatching { recognizer?.cancel() }
                    phase = VoiceDictationPhase.PAUSED
                }
            }
            finalizeTimeoutRunnable = timeout
            mainHandler.postDelayed(timeout, FINALIZE_TIMEOUT_MS)
        }
    }

    fun pauseImmediatelyForBackground() {
        runOnMain {
            if (isDisposed) return@runOnMain
            if (
                phase == VoiceDictationPhase.LISTENING ||
                phase == VoiceDictationPhase.PREPARING ||
                phase == VoiceDictationPhase.FINALIZING
            ) {
                cancelFinalizeTimeout()
                activeSessionToken++
                sessionSettled = true
                commitPendingPartial()
                rmsLevel = 0f
                runCatching { recognizer?.cancel() }
                phase = VoiceDictationPhase.PAUSED
            }
        }
    }

    fun stopAndTakeFinalText(): String {
        val result = combinedText.trim()
        stopSessionInternal()
        return result
    }

    fun stopSession() {
        stopSessionInternal()
    }

    fun dispose() {
        runOnMain {
            if (isDisposed) return@runOnMain
            isDisposed = true
            cancelFinalizeTimeout()
            activeSessionToken++
            sessionSettled = true
            rmsLevel = 0f
            destroyRecognizerSafely()
        }
    }

    private fun stopSessionInternal() {
        runOnMain {
            cancelFinalizeTimeout()
            activeSessionToken++
            sessionSettled = true
            rmsLevel = 0f
            runCatching { recognizer?.cancel() }
            if (!isDisposed && phase != VoiceDictationPhase.PERMISSION_DENIED) {
                phase = VoiceDictationPhase.PAUSED
            }
        }
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (needsRecreate) {
            destroyRecognizerSafely()
            needsRecreate = false
        }
        val existing = recognizer
        if (existing != null) return existing
        return runCatching {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }.getOrNull()?.also { created ->
            recognizer = created
        }
    }

    private fun destroyRecognizerSafely() {
        val target = recognizer ?: return
        recognizer = null
        runCatching { target.cancel() }
        runCatching { target.destroy() }
    }

    private fun commitPendingPartial() {
        val pending = partialText.trim()
        if (pending.isNotEmpty()) {
            accumulatedText = VoiceDictationHelper.mergeTranscript(accumulatedText, pending)
            partialText = ""
        }
    }

    private fun cancelFinalizeTimeout() {
        finalizeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        finalizeTimeoutRunnable = null
    }

    private fun createListener(token: Int): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            phase = VoiceDictationPhase.LISTENING
            statusHint = null
        }

        override fun onBeginningOfSpeech() {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            hasDetectedSpeech = true
            if (phase == VoiceDictationPhase.PREPARING) {
                phase = VoiceDictationPhase.LISTENING
            }
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            if (phase == VoiceDictationPhase.LISTENING || phase == VoiceDictationPhase.PREPARING) {
                rmsLevel = VoiceDictationHelper.normalizeRmsToLevel(rmsdB)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            rmsLevel = 0f
            if (phase == VoiceDictationPhase.LISTENING) {
                phase = VoiceDictationPhase.FINALIZING
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val candidate = matches?.firstOrNull()?.trim().orEmpty()
            if (candidate.isNotEmpty()) {
                hasDetectedSpeech = true
                partialText = candidate
                if (phase == VoiceDictationPhase.PREPARING) {
                    phase = VoiceDictationPhase.LISTENING
                }
            }
        }

        override fun onResults(results: Bundle?) {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            sessionSettled = true
            cancelFinalizeTimeout()
            rmsLevel = 0f

            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val finalSegment = matches?.firstOrNull()?.trim().orEmpty().ifBlank { partialText.trim() }
            if (finalSegment.isNotEmpty()) {
                accumulatedText = VoiceDictationHelper.mergeTranscript(accumulatedText, finalSegment)
            }
            partialText = ""
            statusHint = null
            phase = VoiceDictationPhase.PAUSED
        }

        override fun onError(error: Int) {
            if (isDisposed || token != activeSessionToken || sessionSettled) return
            sessionSettled = true
            cancelFinalizeTimeout()
            rmsLevel = 0f
            commitPendingPartial()

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    markPermissionDenied()
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    if (accumulatedText.isNotBlank()) {
                        statusHint = null
                        phase = VoiceDictationPhase.PAUSED
                    } else {
                        statusHint = "Речь не распознана — нажмите микрофон"
                        phase = VoiceDictationPhase.PAUSED
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    needsRecreate = true
                    statusHint = "Распознавание занято — нажмите микрофон ещё раз"
                    phase = VoiceDictationPhase.ERROR
                }
                SpeechRecognizer.ERROR_AUDIO -> {
                    needsRecreate = true
                    statusHint = "Микрофон занят другим приложением"
                    phase = VoiceDictationPhase.ERROR
                }
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    statusHint = "Нет подключения для распознавания речи"
                    phase = VoiceDictationPhase.ERROR
                }
                else -> {
                    needsRecreate = true
                    statusHint = "Не удалось распознать речь — попробуйте снова"
                    phase = VoiceDictationPhase.ERROR
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

private fun hasAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

private fun buildFallbackSpeechIntent(prompt: String): Intent {
    val ruTag = Locale("ru", "RU").toLanguageTag()
    return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, ruTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, ruTag)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private data class VoiceDictationSessionActions(
    val controller: VoiceDictationController,
    val onToggleMic: () -> Unit,
    val onRequestPermission: () -> Unit,
    val onLaunchSystemFallback: () -> Unit,
)

@Composable
private fun rememberVoiceDictationSession(
    fallbackPrompt: String,
    onFallbackComplete: (String) -> Unit,
    onFallbackDismiss: () -> Unit,
): VoiceDictationSessionActions {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFallbackPrompt by rememberUpdatedState(fallbackPrompt)
    val currentOnFallbackComplete by rememberUpdatedState(onFallbackComplete)
    val currentOnFallbackDismiss by rememberUpdatedState(onFallbackDismiss)

    val controller = remember(context) { VoiceDictationController(context) }
    var fallbackWasAutoTriggered by remember { mutableStateOf(false) }

    val fallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognized = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (recognized.isNotEmpty()) {
                val merged = VoiceDictationHelper.mergeTranscript(controller.accumulatedText, recognized)
                if (fallbackWasAutoTriggered) {
                    currentOnFallbackComplete(merged)
                } else {
                    controller.appendExternalSegment(recognized)
                }
                return@rememberLauncherForActivityResult
            }
        }
        if (fallbackWasAutoTriggered && controller.combinedText.isBlank()) {
            currentOnFallbackDismiss()
        }
    }

    fun launchSystemFallback(autoTriggered: Boolean) {
        fallbackWasAutoTriggered = autoTriggered
        controller.stopSession()
        runCatching {
            fallbackLauncher.launch(buildFallbackSpeechIntent(currentFallbackPrompt))
        }.onFailure {
            Toast.makeText(
                context,
                "Голосовой ввод недоступен на этом устройстве",
                Toast.LENGTH_SHORT,
            ).show()
            if (autoTriggered) {
                currentOnFallbackDismiss()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            controller.startListening()
        } else {
            controller.markPermissionDenied()
        }
    }

    LaunchedEffect(controller) {
        val available = runCatching {
            SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)
        if (!available) {
            launchSystemFallback(autoTriggered = true)
        } else if (hasAudioPermission(context)) {
            controller.startListening()
        } else {
            controller.markRequestingPermission()
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(controller.phase) {
        if (controller.phase == VoiceDictationPhase.LISTENING) {
            while (true) {
                delay(1000L)
                controller.incrementElapsedSecond()
            }
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (
                        controller.phase == VoiceDictationPhase.PERMISSION_DENIED &&
                        hasAudioPermission(context)
                    ) {
                        controller.startListening()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    controller.pauseImmediatelyForBackground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.dispose()
        }
    }

    return VoiceDictationSessionActions(
        controller = controller,
        onToggleMic = {
            when (controller.phase) {
                VoiceDictationPhase.LISTENING,
                VoiceDictationPhase.PREPARING -> controller.pauseListening()
                VoiceDictationPhase.FINALIZING -> Unit
                VoiceDictationPhase.PERMISSION_DENIED,
                VoiceDictationPhase.REQUESTING_PERMISSION -> {
                    if (hasAudioPermission(context)) {
                        controller.startListening()
                    } else {
                        controller.markRequestingPermission()
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                VoiceDictationPhase.PAUSED,
                VoiceDictationPhase.ERROR -> {
                    if (hasAudioPermission(context)) {
                        controller.startListening()
                    } else {
                        controller.markRequestingPermission()
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }
        },
        onRequestPermission = {
            if (hasAudioPermission(context)) {
                controller.startListening()
            } else {
                controller.markRequestingPermission()
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onLaunchSystemFallback = {
            launchSystemFallback(autoTriggered = false)
        },
    )
}

/**
 * Antigravity-style inline floating voice dictation capsule for AiChatScreen composer.
 */
@Composable
fun VoiceDictationComposerBar(
    modifier: Modifier = Modifier,
    placeholder: String = "Скажите ваш вопрос…",
    fallbackPrompt: String = "Скажите ваш вопрос…",
    onCancel: () -> Unit,
    onInsert: (String) -> Unit,
    onSend: ((String) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val session = rememberVoiceDictationSession(
        fallbackPrompt = fallbackPrompt,
        onFallbackComplete = { recognized ->
            if (recognized.isNotBlank()) {
                onInsert(recognized)
            } else {
                onCancel()
            }
        },
        onFallbackDismiss = onCancel,
    )
    val controller = session.controller
    val hasText = controller.combinedText.isNotBlank()

    AntigravityDictationCapsule(
        modifier = modifier.fillMaxWidth(),
        isListening = controller.isActiveListening,
        rmsLevel = controller.rmsLevel,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VoiceDictationStatusHeader(
                phase = controller.phase,
                hasText = hasText,
                hasDetectedSpeech = controller.hasDetectedSpeech,
                elapsedSeconds = controller.elapsedSeconds,
            )

            if (controller.phase == VoiceDictationPhase.PERMISSION_DENIED) {
                VoicePermissionPromptCard(
                    onRequestPermission = session.onRequestPermission,
                    onLaunchFallback = session.onLaunchSystemFallback,
                )
            } else {
                VoiceTranscriptPreviewBox(
                    accumulatedText = controller.accumulatedText,
                    partialText = controller.partialText,
                    placeholder = placeholder,
                    statusHint = controller.statusHint,
                    isError = controller.phase == VoiceDictationPhase.ERROR,
                    maxHeight = 92.dp,
                    useInsetSurface = false,
                )

                AntigravityVoiceWaveform(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    rmsLevel = controller.rmsLevel,
                    isListening = controller.isActiveListening,
                    isPreparing = controller.isPreparingOrFinalizing,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        controller.stopSession()
                        onCancel()
                    },
                    modifier = Modifier.size(42.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Отменить диктовку",
                        modifier = Modifier.size(20.dp),
                    )
                }

                VoiceMicTogglePill(
                    phase = controller.phase,
                    hasText = hasText,
                    compact = true,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        session.onToggleMic()
                    },
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            val finalText = controller.stopAndTakeFinalText()
                            if (finalText.isNotBlank()) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onInsert(finalText)
                            }
                        },
                        enabled = hasText,
                        modifier = Modifier.size(42.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Вставить текст",
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    if (onSend != null) {
                        FilledIconButton(
                            onClick = {
                                val finalText = controller.stopAndTakeFinalText()
                                if (finalText.isNotBlank()) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSend(finalText)
                                }
                            },
                            enabled = hasText,
                            modifier = Modifier.size(42.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Отправить сообщение",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Antigravity-style floating bottom overlay modal sheet for LessonDetailBottomSheet voice summary.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceDictationModalSheet(
    title: String = "Голосовая диктовка",
    subtitle: String? = null,
    placeholder: String = "Продиктуйте главное с урока…",
    fallbackPrompt: String = placeholder,
    confirmLabel: String = "Готово",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        windowInsets = WindowInsets(0, 0, 0, 0),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        val session = rememberVoiceDictationSession(
            fallbackPrompt = fallbackPrompt,
            onFallbackComplete = { recognized ->
                if (recognized.isNotBlank()) {
                    onConfirm(recognized)
                } else {
                    onDismiss()
                }
            },
            onFallbackDismiss = onDismiss,
        )
        val controller = session.controller
        val hasText = controller.combinedText.isNotBlank()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 14.dp),
        ) {
            AntigravityDictationCapsule(
                modifier = Modifier.fillMaxWidth(),
                isListening = controller.isActiveListening,
                rmsLevel = controller.rmsLevel,
                shadowElevation = 12.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Subtle minimalist drag indicator
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(34.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)),
                    )

                    // Title + optional subject chip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            ) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    VoiceDictationStatusHeader(
                        phase = controller.phase,
                        hasText = hasText,
                        hasDetectedSpeech = controller.hasDetectedSpeech,
                        elapsedSeconds = controller.elapsedSeconds,
                    )

                    if (controller.phase == VoiceDictationPhase.PERMISSION_DENIED) {
                        VoicePermissionPromptCard(
                            onRequestPermission = session.onRequestPermission,
                            onLaunchFallback = session.onLaunchSystemFallback,
                        )
                    } else {
                        VoiceTranscriptPreviewBox(
                            accumulatedText = controller.accumulatedText,
                            partialText = controller.partialText,
                            placeholder = placeholder,
                            statusHint = controller.statusHint,
                            isError = controller.phase == VoiceDictationPhase.ERROR,
                            maxHeight = 164.dp,
                            useInsetSurface = true,
                        )

                        AntigravityVoiceWaveform(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            rmsLevel = controller.rmsLevel,
                            isListening = controller.isActiveListening,
                            isPreparing = controller.isPreparingOrFinalizing,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                controller.stopSession()
                                onDismiss()
                            },
                            modifier = Modifier.size(46.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Отмена",
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        VoiceMicTogglePill(
                            phase = controller.phase,
                            hasText = hasText,
                            compact = false,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                session.onToggleMic()
                            },
                        )

                        Button(
                            onClick = {
                                val finalText = controller.stopAndTakeFinalText()
                                if (finalText.isNotBlank()) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onConfirm(finalText)
                                }
                            },
                            enabled = hasText,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            modifier = Modifier.height(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = confirmLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AntigravityDictationCapsule(
    isListening: Boolean,
    rmsLevel: Float,
    shadowElevation: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    val animatedBorderAlpha by animateFloatAsState(
        targetValue = if (isListening) (0.25f + rmsLevel * 0.22f).coerceIn(0.25f, 0.47f) else 0.25f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "voice_capsule_border_alpha",
    )
    val borderColor by animateColorAsState(
        targetValue = if (isListening) {
            primary.copy(alpha = animatedBorderAlpha)
        } else {
            outlineVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(durationMillis = 220),
        label = "voice_capsule_border_color",
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        shadowElevation = shadowElevation,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            primary.copy(alpha = if (isListening) 0.08f else 0.03f),
                            tertiary.copy(alpha = if (isListening) 0.05f else 0.02f),
                            Color.Transparent,
                        ),
                    ),
                ),
        ) {
            content()
        }
    }
}

@Composable
private fun VoiceDictationStatusHeader(
    phase: VoiceDictationPhase,
    hasText: Boolean,
    hasDetectedSpeech: Boolean,
    elapsedSeconds: Int,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_recording_dot")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "voice_dot_pulse",
    )

    val dotColor by animateColorAsState(
        targetValue = when (phase) {
            VoiceDictationPhase.LISTENING -> MaterialTheme.colorScheme.error
            VoiceDictationPhase.PREPARING,
            VoiceDictationPhase.FINALIZING,
            VoiceDictationPhase.REQUESTING_PERMISSION -> MaterialTheme.colorScheme.primary
            VoiceDictationPhase.PERMISSION_DENIED,
            VoiceDictationPhase.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.72f)
            VoiceDictationPhase.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        },
        animationSpec = tween(durationMillis = 200),
        label = "voice_dot_color",
    )

    val statusText = when (phase) {
        VoiceDictationPhase.REQUESTING_PERMISSION -> "Запрос микрофона…"
        VoiceDictationPhase.PERMISSION_DENIED -> "Нет доступа к микрофону"
        VoiceDictationPhase.PREPARING -> "Подключение…"
        VoiceDictationPhase.LISTENING -> if (hasText || hasDetectedSpeech) "Слушаю…" else "Говорите…"
        VoiceDictationPhase.FINALIZING -> "Обработка…"
        VoiceDictationPhase.PAUSED -> if (hasText) "Пауза · нажмите микрофон, чтобы добавить" else "Пауза"
        VoiceDictationPhase.ERROR -> "Пауза"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier.size(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (phase == VoiceDictationPhase.LISTENING || phase == VoiceDictationPhase.PREPARING) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        val haloRadius = size.minDimension * (0.28f + 0.22f * pulseProgress)
                        val haloAlpha = (1f - pulseProgress) * 0.42f
                        drawCircle(
                            color = dotColor.copy(alpha = haloAlpha),
                            radius = haloRadius,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (phase == VoiceDictationPhase.PAUSED) 0.76f else 0.94f,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f),
        ) {
            Text(
                text = VoiceDictationHelper.formatDuration(elapsedSeconds),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
                color = if (phase == VoiceDictationPhase.LISTENING) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun VoiceTranscriptPreviewBox(
    accumulatedText: String,
    partialText: String,
    placeholder: String,
    statusHint: String?,
    isError: Boolean,
    maxHeight: Dp,
    useInsetSurface: Boolean,
) {
    val cleanAccumulated = accumulatedText.trim()
    val cleanPartial = partialText.trim()
    val combined = VoiceDictationHelper.mergeTranscript(cleanAccumulated, cleanPartial)
    val scrollState = rememberScrollState()

    LaunchedEffect(combined) {
        if (combined.isNotEmpty()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    val containerModifier = if (useInsetSurface) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.74f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp)
    }

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (useInsetSurface) 48.dp else 22.dp, max = maxHeight)
                .verticalScroll(scrollState),
        ) {
            if (combined.isNotEmpty()) {
                val committedColor = MaterialTheme.colorScheme.onSurface
                val streamingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.64f)
                val annotated = remember(cleanAccumulated, cleanPartial, committedColor, streamingColor) {
                    buildAnnotatedString {
                        if (cleanAccumulated.isNotEmpty()) {
                            withStyle(SpanStyle(color = committedColor)) {
                                append(cleanAccumulated)
                            }
                        }
                        if (cleanPartial.isNotEmpty()) {
                            if (cleanAccumulated.isNotEmpty()) {
                                val startsWithPunct = cleanPartial.first() in setOf('.', ',', '!', '?', ':', ';')
                                if (!startsWithPunct) append(" ")
                            }
                            withStyle(SpanStyle(color = streamingColor)) {
                                append(cleanPartial)
                            }
                        }
                    }
                }
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        AnimatedVisibility(
            visible = !statusHint.isNullOrBlank(),
            enter = fadeIn(tween(180)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically(),
        ) {
            Text(
                text = statusHint.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun VoicePermissionPromptCard(
    onRequestPermission: () -> Unit,
    onLaunchFallback: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MicOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = "Нужен доступ к микрофону для живой диктовки",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRequestPermission,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "Разрешить",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = { openAppSettings(context) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Настройки",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = onLaunchFallback,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Системный",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceMicTogglePill(
    phase: VoiceDictationPhase,
    hasText: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isListening = phase == VoiceDictationPhase.LISTENING || phase == VoiceDictationPhase.PREPARING
    val isBusy = phase == VoiceDictationPhase.FINALIZING

    val containerColor by animateColorAsState(
        targetValue = if (isListening) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(durationMillis = 200),
        label = "voice_mic_pill_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isListening) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 200),
        label = "voice_mic_pill_fg",
    )

    val label = when {
        isListening -> "Пауза"
        isBusy -> "Секунду…"
        hasText -> "Додиктовать"
        else -> "Говорить"
    }

    FilledTonalButton(
        onClick = onClick,
        enabled = !isBusy,
        shape = CircleShape,
        modifier = modifier.height(if (compact) 42.dp else 46.dp),
        contentPadding = PaddingValues(
            horizontal = if (compact) 14.dp else 16.dp,
            vertical = 8.dp,
        ),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Icon(
            imageVector = if (isListening) Icons.Rounded.Pause else Icons.Rounded.Mic,
            contentDescription = label,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Antigravity live equalizer waveform: 22 rounded vertical bars reacting smoothly to microphone RMS
 * with spring-like per-bar damping, traveling harmonic ripples, and calm breathing on silence.
 */
@Composable
private fun AntigravityVoiceWaveform(
    rmsLevel: Float,
    isListening: Boolean,
    isPreparing: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)

    val latestRms by rememberUpdatedState(rmsLevel)
    val latestIsListening by rememberUpdatedState(isListening)
    val latestIsPreparing by rememberUpdatedState(isPreparing)

    val smoothedGlowLevel by animateFloatAsState(
        targetValue = if (isListening) rmsLevel else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "voice_wave_glow",
    )

    val barLevels = remember { FloatArray(WAVEFORM_BAR_COUNT) { 0.12f } }
    val rmsTrail = remember { FloatArray(WAVEFORM_BAR_COUNT) { 0f } }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        var lastFrameNanos = 0L
        var elapsedSec = 0f
        var trailTimer = 0f

        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                lastFrameNanos = frameNanos
                elapsedSec += dt
                trailTimer += dt

                val listeningNow = latestIsListening
                val preparingNow = latestIsPreparing
                val currentRms = if (listeningNow) latestRms.coerceIn(0f, 1f) else 0f

                // Propagate live RMS from center outward ~25 times/sec for fluid liquid-wave motion
                if (trailTimer >= 0.04f) {
                    trailTimer = 0f
                    val center = WAVEFORM_BAR_COUNT / 2
                    for (i in 0 until center - 1) {
                        rmsTrail[i] = rmsTrail[i + 1] * 0.94f
                    }
                    for (i in WAVEFORM_BAR_COUNT - 1 downTo center + 1) {
                        rmsTrail[i] = rmsTrail[i - 1] * 0.94f
                    }
                    rmsTrail[center] = currentRms
                    if (center - 1 >= 0) {
                        rmsTrail[center - 1] = (currentRms * 0.96f + rmsTrail[center - 1] * 0.04f)
                    }
                }

                for (i in 0 until WAVEFORM_BAR_COUNT) {
                    val normPos = (i + 0.5f) / WAVEFORM_BAR_COUNT.toFloat()
                    val bellEnvelope = 0.34f + 0.66f * sin(PI * normPos).toFloat().coerceAtLeast(0f).pow(0.85f)

                    val target = when {
                        listeningNow -> {
                            val voiceEnergy = maxOf(currentRms * 0.72f, rmsTrail[i])
                            val breathingWave =
                                0.5f + 0.5f * sin(elapsedSec * 2.5f - i * 0.36f)
                            val idleHeight = 0.14f + 0.13f * breathingWave * bellEnvelope
                            if (voiceEnergy > 0.03f) {
                                val harmonicA = 0.5f + 0.5f * sin(elapsedSec * 6.2f - i * 0.56f)
                                val harmonicB = 0.5f + 0.5f * cos(elapsedSec * 4.1f + i * 0.43f)
                                val ripple = 0.58f + 0.42f * (0.6f * harmonicA + 0.4f * harmonicB)
                                (idleHeight + voiceEnergy * 0.88f * bellEnvelope * ripple).coerceIn(0.14f, 1f)
                            } else {
                                idleHeight
                            }
                        }
                        preparingNow -> {
                            val shimmer = 0.5f + 0.5f * sin(elapsedSec * 4.4f - i * 0.48f)
                            0.14f + 0.18f * shimmer * bellEnvelope
                        }
                        else -> 0.11f
                    }

                    val current = barLevels[i]
                    val speed = if (target > current) 19f else 9.5f
                    val alpha = 1f - exp(-dt * speed)
                    barLevels[i] = current + (target - current) * alpha
                }

                frameTick = frameNanos
            }
        }
    }

    Canvas(modifier = modifier) {
        // Read frameTick strictly inside Canvas draw phase to avoid parent recompositions
        if (frameTick == Long.MIN_VALUE) return@Canvas

        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val centerY = height / 2f

        // Soft ambient glow beneath active waveform
        if (isListening || smoothedGlowLevel > 0.01f) {
            val glowAlpha = (0.07f + smoothedGlowLevel * 0.14f).coerceIn(0f, 0.24f)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        primary.copy(alpha = glowAlpha),
                        tertiary.copy(alpha = glowAlpha * 0.9f),
                        primary.copy(alpha = glowAlpha),
                        Color.Transparent,
                    ),
                ),
                topLeft = Offset(0f, centerY - height * 0.34f),
                size = Size(width, height * 0.68f),
                cornerRadius = CornerRadius(height * 0.34f, height * 0.34f),
            )
        }

        val barWidth = (width / (WAVEFORM_BAR_COUNT * 2.05f))
            .coerceIn(2.6.dp.toPx(), 4.2.dp.toPx())
        val totalBarsWidth = barWidth * WAVEFORM_BAR_COUNT
        val spacing = if (WAVEFORM_BAR_COUNT > 1) {
            ((width - totalBarsWidth) / (WAVEFORM_BAR_COUNT - 1)).coerceAtLeast(2.dp.toPx())
        } else {
            0f
        }
        val actualContentWidth = totalBarsWidth + spacing * (WAVEFORM_BAR_COUNT - 1)
        val startX = ((width - actualContentWidth) / 2f).coerceAtLeast(0f)

        val minBarHeight = barWidth * 1.15f
        val maxBarHeight = (height * 0.92f).coerceAtLeast(minBarHeight)
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        val activeBrush = Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = 0.68f),
                primary,
                tertiary,
                primary,
                primary.copy(alpha = 0.68f),
            ),
            startX = startX,
            endX = startX + actualContentWidth,
        )

        val isActiveVisual = isListening || isPreparing
        for (i in 0 until WAVEFORM_BAR_COUNT) {
            val level = barLevels[i].coerceIn(0f, 1f)
            val barHeight = (minBarHeight + level * (maxBarHeight - minBarHeight))
                .coerceIn(minBarHeight, maxBarHeight)
            val x = startX + i * (barWidth + spacing)
            val top = centerY - barHeight / 2f

            if (isActiveVisual) {
                drawRoundRect(
                    brush = activeBrush,
                    topLeft = Offset(x, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            } else {
                drawRoundRect(
                    color = mutedColor,
                    topLeft = Offset(x, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }
    }
}
