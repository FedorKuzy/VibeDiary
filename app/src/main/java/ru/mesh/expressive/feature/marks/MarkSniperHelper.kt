package ru.mesh.expressive.feature.marks

import ru.mesh.expressive.data.model.MarkItem
import kotlin.math.ceil

enum class MarkSniperKind {
    UPGRADE_CLOSE, // Например: "+1×5 → 5"
    RISK_DROP,     // Например: "Риск: −1×3"
    SAFE_MARGIN    // Например: "Запас: 2×4"
}

data class MarkSniperBadge(
    val text: String,
    val kind: MarkSniperKind
)

/**
 * Чистый JVM-калькулятор тактической подсказки «Снайпер оценок» прямо на плитке предмета.
 * Вычисляет минимальное число пятёрок (вес ×1) до следующего порога или запас/риск падения.
 */
object MarkSniperHelper {

    fun compute(
        marks: List<MarkItem>,
        showWeighted: Boolean = true,
        limit5: Double = 4.60,
        limit4: Double = 3.60,
        limit3: Double = 2.60
    ): MarkSniperBadge? {
        val valid = marks.filter { (!it.isPoint || it.isPointExpired) && it.effectiveValue in 2..5 }
        if (valid.isEmpty()) return null

        val sum = valid.sumOf { m ->
            val w = if (showWeighted) m.weight.coerceAtLeast(0.1) else 1.0
            m.effectiveValue * w
        }
        val totalW = valid.sumOf { m -> if (showWeighted) m.weight.coerceAtLeast(0.1) else 1.0 }
        if (totalW <= 0.0) return null
        val avg = sum / totalW

        // 1. Проверяем, сколько пятёрок (×1) не хватает до следующего целого порога
        val targetInfo: Pair<Double, Int>? = when {
            avg < limit3 -> limit3 to 3
            avg < limit4 -> limit4 to 4
            avg < limit5 -> limit5 to 5
            else -> null
        }

        if (targetInfo != null) {
            val (targetThreshold, targetGrade) = targetInfo
            // (sum + 5*n) / (totalW + n) >= targetThreshold => n >= (targetThreshold * totalW - sum) / (5 - targetThreshold)
            val denom = 5.0 - targetThreshold
            if (denom > 0.01) {
                val needed = ceil(((targetThreshold * totalW - sum) / denom) - 1e-9).toInt().coerceAtLeast(1)
                if (needed in 1..4) {
                    return MarkSniperBadge(
                        text = "+${needed}×5 → $targetGrade",
                        kind = MarkSniperKind.UPGRADE_CLOSE
                    )
                }
            }
        }

        // 2. Если уже на 5 (или 4), проверяем риск падения от одной 3 или 4
        val floorThreshold = when {
            avg >= limit5 -> limit5
            avg >= limit4 -> limit4
            avg >= limit3 -> limit3
            else -> return null
        }
        val avgAfterOne3 = (sum + 3.0) / (totalW + 1.0)
        val avgAfterOne4 = (sum + 4.0) / (totalW + 1.0)

        return when {
            avg >= limit5 && avgAfterOne4 < limit5 -> MarkSniperBadge(
                text = "Риск: −1×4",
                kind = MarkSniperKind.RISK_DROP
            )
            avgAfterOne3 < floorThreshold -> MarkSniperBadge(
                text = "Риск: −1×3",
                kind = MarkSniperKind.RISK_DROP
            )
            avg >= limit5 -> {
                // Сколько четвёрок подряд можно выдержать, оставаясь >= limit5
                var safe4 = 0
                while (safe4 < 5 && (sum + 4.0 * (safe4 + 1)) / (totalW + safe4 + 1) >= limit5) {
                    safe4++
                }
                if (safe4 >= 1) {
                    MarkSniperBadge(text = "Запас: ${safe4}×4", kind = MarkSniperKind.SAFE_MARGIN)
                } else null
            }
            else -> null
        }
    }
}
