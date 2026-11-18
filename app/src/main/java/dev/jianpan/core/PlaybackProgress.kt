package dev.jianpan.core

import java.security.MessageDigest

data class RemotePlaybackProgress(
    val positionMs: Long,
    val updatedAt: Long = 0,
    val completed: Boolean = false,
)

data class PlaybackProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val completed: Boolean = false,
    val pendingSync: Boolean = false,
) {
    val watchedFraction: Float
        get() = when {
            completed -> 1f
            durationMs > 0 -> (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0).toFloat()
            else -> 0f
        }

    fun resumePosition() =
        when {
            completed -> 0L
            durationMs > 0 && positionMs >= durationMs - 1500 -> 0L
            else -> positionMs.coerceAtLeast(0)
        }
}

fun playbackProgressKey(owner: String, node: Node): String {
    require(owner.isNotBlank())
    // Stable file IDs survive rename/move; size distinguishes replacement content.
    val identity = node.remoteId.takeUnless { it.isBlank() || it == "0" } ?: node.path
    return MessageDigest.getInstance("SHA-256")
        .digest("${node.provider}:$owner:$identity:${node.size}".toByteArray())
        .joinToString("") { "%02x".format(it) }
}

fun mergePlaybackProgress(
    local: PlaybackProgress?,
    remote: RemotePlaybackProgress?,
    now: Long,
): PlaybackProgress? {
    if (remote == null) return local
    if (
        local?.pendingSync == true && (remote.updatedAt <= 0 || local.updatedAt >= remote.updatedAt)
    )
        return local
    if (local != null && remote.updatedAt > 0 && local.updatedAt > remote.updatedAt) return local
    return PlaybackProgress(
        remote.positionMs,
        local?.durationMs ?: 0,
        remote.updatedAt.takeIf { it > 0 } ?: now,
        remote.completed,
    )
}
