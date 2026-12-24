package ru.mesh.expressive.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import androidx.core.text.HtmlCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import ru.mesh.expressive.data.model.HomeworkItem
import java.util.Locale

data class HomeworkTtsState(
    val isReady: Boolean = false,
    val isLanguageMissing: Boolean = false,
    val isPlaying: Boolean = false,
    val currentIndex: Int = 0,
    val total: Int = 0,
    val speed: Float = 1.0f,
    val isFinished: Boolean = false
)

/** Lifecycle-safe offline TextToSpeech wrapper reading homework items sequentially. */
class HomeworkTtsPlayer(context: Context) : DefaultLifecycleObserver {

    companion object {
        val SPEEDS = listOf(1.0f, 1.25f, 1.5f)
        private const val UTTERANCE_PREFIX = "hw_tts_"

        fun stripHtml(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val plain = runCatching {
                HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
            }.getOrElse {
                raw.replace(Regex("(?i)<br\\s*/?>"), " ")
                    .replace(Regex("(?i)</p>|</div>|</li>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
            }
            return plain
                .replace('\u00A0', ' ')
                .replace('\uFFFC', ' ')
                .replace(Regex("https?://\\S+"), " ссылка ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun buildSpeechText(item: HomeworkItem): String {
            val body = stripHtml(item.description).ifBlank { "задание без описания" }
            val subject = item.subject.trim()
            return if (subject.isBlank()) body else "$subject. $body"
        }
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var items: List<String> = emptyList()
    private var generation = 0

    private val _state = MutableStateFlow(HomeworkTtsState())
    val state: StateFlow<HomeworkTtsState> = _state.asStateFlow()

    init {
        tts = TextToSpeech(appContext) { status ->
            mainHandler.post {
                val engine = tts
                if (status != TextToSpeech.SUCCESS || engine == null) {
                    _state.update { it.copy(isReady = false, isLanguageMissing = true) }
                    return@post
                }
                val langResult = engine.setLanguage(Locale("ru", "RU"))
                val missing = langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                engine.setSpeechRate(_state.value.speed)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        val parsed = parseUtterance(utteranceId) ?: return
                        mainHandler.post { onItemDone(parsed.first, parsed.second) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        val parsed = parseUtterance(utteranceId) ?: return
                        mainHandler.post { onItemDone(parsed.first, parsed.second) }
                    }
                })
                _state.update { it.copy(isReady = !missing, isLanguageMissing = missing) }
            }
        }
    }

    private fun parseUtterance(id: String?): Pair<Int, Int>? {
        val parts = id?.removePrefix(UTTERANCE_PREFIX)?.split("_") ?: return null
        val gen = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val idx = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return gen to idx
    }

    fun load(homework: List<HomeworkItem>) {
        stopInternal()
        items = homework.map { buildSpeechText(it) }
        _state.update { it.copy(total = items.size, currentIndex = 0, isPlaying = false, isFinished = false) }
    }

    fun play() {
        if (!_state.value.isReady || items.isEmpty()) return
        val start = if (_state.value.isFinished) 0 else _state.value.currentIndex
        speakAt(start)
    }

    fun pause() {
        generation++
        tts?.stop()
        _state.update { it.copy(isPlaying = false) }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun next() = jumpTo(_state.value.currentIndex + 1)

    fun previous() = jumpTo(_state.value.currentIndex - 1)

    fun jumpTo(index: Int) {
        if (items.isEmpty()) return
        val target = index.coerceIn(0, items.lastIndex)
        if (_state.value.isPlaying) {
            speakAt(target)
        } else {
            _state.update { it.copy(currentIndex = target, isFinished = false) }
        }
    }

    fun cycleSpeed() {
        val cur = _state.value.speed
        val next = SPEEDS[(SPEEDS.indexOfFirst { it == cur }.coerceAtLeast(0) + 1) % SPEEDS.size]
        setSpeed(next)
    }

    fun setSpeed(speed: Float) {
        tts?.setSpeechRate(speed)
        val wasPlaying = _state.value.isPlaying
        _state.update { it.copy(speed = speed) }
        if (wasPlaying) speakAt(_state.value.currentIndex)
    }

    private fun speakAt(index: Int) {
        val engine = tts ?: return
        if (index !in items.indices) return
        generation++
        val gen = generation
        engine.stop()
        engine.setSpeechRate(_state.value.speed)
        _state.update { it.copy(currentIndex = index, isPlaying = true, isFinished = false) }
        engine.speak(items[index], TextToSpeech.QUEUE_FLUSH, null, "$UTTERANCE_PREFIX${gen}_$index")
    }

    private fun onItemDone(gen: Int, index: Int) {
        if (gen != generation || !_state.value.isPlaying) return
        if (index < items.lastIndex) {
            speakAt(index + 1)
        } else {
            _state.update { it.copy(isPlaying = false, isFinished = true) }
        }
    }

    private fun stopInternal() {
        generation++
        tts?.stop()
    }

    override fun onStop(owner: LifecycleOwner) {
        if (_state.value.isPlaying) pause()
    }

    override fun onDestroy(owner: LifecycleOwner) = release()

    fun release() {
        generation++
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        _state.update { it.copy(isReady = false, isPlaying = false) }
    }
}
