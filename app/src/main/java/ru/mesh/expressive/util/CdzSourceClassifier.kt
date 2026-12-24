package ru.mesh.expressive.util

import ru.mesh.expressive.data.model.HomeworkItem
import java.net.URI

/**
 * Источник цифрового задания в домашней работе:
 * - [MESH_CDZ]: нативное ЦДЗ МЭШ / Физикон (поддерживает нативный решатель и пакетное авторешение).
 * - [EXTERNAL_NON_MESH]: сторонний внешний ресурс (ЯКласс, Учи.ру, Фоксфорд, Google Forms и др.) —
 *   необязательное/внешнее, авторешение МЭШ недоступно.
 * - [NONE]: обычное домашнее задание без цифрового теста.
 */
enum class CdzSourceKind {
    MESH_CDZ,
    EXTERNAL_NON_MESH,
    NONE,
}

private val urlExtractRegex = Regex("""https?://[^\s<>)\]"']+""", RegexOption.IGNORE_CASE)

private val meshExactHosts = setOf(
    "uchebnik.mos.ru",
    "school.mos.ru",
    "mes-physicon.mos.ru",
    "dnevnik.mos.ru",
    "mes.mos.ru",
    "obrnadzor.mos.ru",
)

private val meshPathHints = listOf(
    "/launcher/",
    "/exam/challenge",
    "/exam/test",
    "/test_spec",
    "/material_app/",
    "/training/",
    "/cdz/",
    "/eom/",
    "fizikon",
    "physicon",
)

/**
 * Возвращает `true`, если ссылка относится к МЭШ / Физикон ЦДЗ.
 */
fun isMeshNativeCdzUrl(url: String?): Boolean {
    val raw = url?.trim().orEmpty()
    if (raw.isBlank()) return false
    val lower = raw.lowercase()

    // Относительные пути запуска МЭШ
    if (lower.startsWith("/launcher/") || lower.startsWith("/exam/")) return true

    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
        return false
    }

    val host = extractHostLower(raw) ?: return false
    if (host in meshExactHosts ||
        host.endsWith(".uchebnik.mos.ru") ||
        host.endsWith(".school.mos.ru") ||
        host.endsWith(".mes-physicon.mos.ru")
    ) {
        return true
    }

    if (host.contains("fizikon") || host.contains("physicon")) {
        return true
    }

    if (host == "mos.ru" || host.endsWith(".mos.ru")) {
        if (meshPathHints.any { lower.contains(it) }) return true
    }

    return false
}

/**
 * Возвращает `true` для непустой http/https-ссылки, которая НЕ относится к МЭШ/Физикон.
 */
fun isExternalNonMeshCdzUrl(url: String?): Boolean {
    val raw = url?.trim().orEmpty()
    if (raw.isBlank()) return false
    val lower = raw.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    if (extractHostLower(raw).isNullOrBlank()) return false
    return !isMeshNativeCdzUrl(raw)
}

/**
 * Извлекает читаемый домен внешнего ресурса (например, `"yaklass.ru"`, `"uchi.ru"`).
 */
fun extractExternalDomainLabel(url: String?): String? {
    val host = extractHostLower(url?.trim().orEmpty()) ?: return null
    val cleaned = host.removePrefix("www.").trim('.')
    return cleaned.takeIf { it.isNotBlank() }
}

/**
 * Извлекает все http/https URL из текста задания.
 */
fun extractUrlsFromText(text: String?): List<String> {
    if (text.isNullOrBlank()) return emptyList()
    return urlExtractRegex.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', '?', ')') }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()
}

/**
 * Классифицирует домашнее задание по типу цифрового теста:
 * МЭШ ЦДЗ, внешний сторонний ресурс (не МЭШ) или обычное ДЗ.
 */
fun classifyHomeworkCdz(homework: HomeworkItem): CdzSourceKind {
    val testUrls = buildList {
        homework.testMaterials.forEach { mat ->
            val u = mat.url?.trim()
            if (!u.isNullOrBlank()) add(u)
        }
        val direct = homework.digitalTestUrl?.trim()
        if (!direct.isNullOrBlank()) add(direct)
    }

    if (testUrls.any { isMeshNativeCdzUrl(it) }) {
        return CdzSourceKind.MESH_CDZ
    }
    if (testUrls.any { isExternalNonMeshCdzUrl(it) }) {
        return CdzSourceKind.EXTERNAL_NON_MESH
    }

    val descUrls = extractUrlsFromText(homework.description)
    if (descUrls.any { isMeshNativeCdzUrl(it) }) {
        return CdzSourceKind.MESH_CDZ
    }

    val hasMeshRefs = !homework.materialRefs.isNullOrEmpty()
    if (hasMeshRefs) {
        return CdzSourceKind.MESH_CDZ
    }

    if (homework.hasDigitalTest) {
        return if (descUrls.isNotEmpty() && descUrls.all { isExternalNonMeshCdzUrl(it) }) {
            CdzSourceKind.EXTERNAL_NON_MESH
        } else {
            CdzSourceKind.MESH_CDZ
        }
    }

    if (descUrls.any { isExternalNonMeshCdzUrl(it) }) {
        return CdzSourceKind.EXTERNAL_NON_MESH
    }

    return CdzSourceKind.NONE
}

private fun extractHostLower(rawUrl: String): String? {
    if (rawUrl.isBlank()) return null
    val parsed = runCatching { URI(rawUrl).host }.getOrNull()
    if (!parsed.isNullOrBlank()) return parsed.lowercase()
    val fallback = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE)
        .find(rawUrl)?.groupValues?.getOrNull(1)
    return fallback?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
}
