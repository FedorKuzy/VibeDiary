package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.mesh.expressive.data.model.MarkItem
import java.time.LocalDate

enum class MarkSpoilerAnimation(val title: String, val subtitle: String) {
    SCRATCH("Стирание", "Мягкое стирание туманного слоя"),
    FLIP_3D("3D-переворот", "Карточка крутится с пружиной"),
    CONFETTI("Конфетти", "Вспышка искр для хороших оценок"),
    FROST("Оттаивание", "Ледяное стекло растворяется"),
    SLOT_ROLL("Барабан", "Цифры прокручиваются как рулетка"),
    LIQUID_RIPPLE("Волна стекла", "Расходящиеся оптические кольца"),
    SHATTER("Осколки", "Стеклянная оболочка рассыпается"),
    GLITCH("Неон-глитч", "Киберпанк RGB-вспышка"),
    HEARTBEAT("Пульс + сияние", "Двойной удар сердца и золотой ореол")
}

enum class MarkSpoilerScope(val title: String, val subtitle: String) {
    NEW_ONLY("Только новые", "Скрывать оценки за последние 3 дня"),
    ALL("Все оценки", "Скрывать любую оценку до нажатия")
}

data class MarkSpoilerState(
    val enabled: Boolean = false,
    val scope: MarkSpoilerScope = MarkSpoilerScope.NEW_ONLY,
    val animation: MarkSpoilerAnimation = MarkSpoilerAnimation.FLIP_3D,
    val revealedIds: Set<String> = emptySet()
)

object MarkSpoilerStore {
    private const val PREFS = "vibe_mark_spoiler_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SCOPE = "scope"
    private const val KEY_ANIM = "animation"
    private const val KEY_REVEALED = "revealed_ids"
    private const val MAX_REVEALED = 1500

    private val _state = MutableStateFlow(MarkSpoilerState())
    val state: StateFlow<MarkSpoilerState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val enabled = prefs.getBoolean(KEY_ENABLED, false)
            val scope = MarkSpoilerScope.entries.firstOrNull {
                it.name == prefs.getString(KEY_SCOPE, MarkSpoilerScope.NEW_ONLY.name)
            } ?: MarkSpoilerScope.NEW_ONLY
            val anim = MarkSpoilerAnimation.entries.firstOrNull {
                it.name == prefs.getString(KEY_ANIM, MarkSpoilerAnimation.FLIP_3D.name)
            } ?: MarkSpoilerAnimation.FLIP_3D
            val revealed = prefs.getStringSet(KEY_REVEALED, emptySet())
                ?.filter { it.isNotBlank() }
                ?.toSet()
                .orEmpty()
            _state.value = MarkSpoilerState(
                enabled = enabled,
                scope = scope,
                animation = anim,
                revealedIds = revealed
            )
            loaded = true
        }
    }

    private fun persist(context: Context, next: MarkSpoilerState) {
        _state.value = next
        val trimmed = if (next.revealedIds.size > MAX_REVEALED) {
            next.revealedIds.toList().takeLast(MAX_REVEALED).toSet()
        } else {
            next.revealedIds
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putString(KEY_SCOPE, next.scope.name)
            .putString(KEY_ANIM, next.animation.name)
            .putStringSet(KEY_REVEALED, trimmed)
            .apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        load(context)
        persist(context, _state.value.copy(enabled = enabled))
    }

    fun setScope(context: Context, scope: MarkSpoilerScope) {
        load(context)
        persist(context, _state.value.copy(scope = scope))
    }

    fun setAnimation(context: Context, animation: MarkSpoilerAnimation) {
        load(context)
        persist(context, _state.value.copy(animation = animation))
    }

    fun reveal(context: Context, markKey: String) {
        load(context)
        if (markKey.isBlank() || markKey in _state.value.revealedIds) return
        persist(context, _state.value.copy(revealedIds = _state.value.revealedIds + markKey))
    }

    fun revealAll(context: Context, markKeys: Collection<String>) {
        load(context)
        if (markKeys.isEmpty()) return
        persist(context, _state.value.copy(revealedIds = _state.value.revealedIds + markKeys.filter { it.isNotBlank() }))
    }

    fun hideAllAgain(context: Context) {
        load(context)
        persist(context, _state.value.copy(revealedIds = emptySet()))
    }

    fun canonicalKey(mark: MarkItem): String {
        val cleanId = mark.id.trim()
        if (cleanId.isNotBlank()) return "id:$cleanId"
        val datePart = mark.date.substringBefore("T").trim()
        return "${mark.subject.trim().lowercase()}|$datePart|${mark.rawValue}|${mark.weight}"
    }

    fun shouldHideMark(
        state: MarkSpoilerState,
        mark: MarkItem,
        today: LocalDate = LocalDate.now()
    ): Boolean {
        if (!state.enabled) return false
        if (mark.isPoint && !mark.isPointExpired) return false
        val key = canonicalKey(mark)
        if (key in state.revealedIds) return false
        return when (state.scope) {
            MarkSpoilerScope.ALL -> true
            MarkSpoilerScope.NEW_ONLY -> isRecentMark(mark, today, maxDaysAgo = 3)
        }
    }

    internal fun isRecentMark(mark: MarkItem, today: LocalDate, maxDaysAgo: Long = 3): Boolean {
        val rawDate = (mark.createdAt ?: mark.date).substringBefore("T").trim()
        val parsed = runCatching { LocalDate.parse(rawDate.take(10)) }.getOrNull() ?: return false
        val diff = java.time.temporal.ChronoUnit.DAYS.between(parsed, today)
        return diff in 0..maxDaysAgo
    }
}
