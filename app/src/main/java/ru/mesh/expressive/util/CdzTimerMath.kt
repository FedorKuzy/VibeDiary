package ru.mesh.expressive.util

/** Total CDZ auto-finish delay: perTaskSeconds * taskCount (both clamped to >= 1). */
fun cdzPerTaskTotalSeconds(perTaskSeconds: Int, taskCount: Int): Long =
    perTaskSeconds.coerceAtLeast(1).toLong() * taskCount.coerceAtLeast(1).toLong()
