package dev.jianpan.core

/** Hints contain no signed URLs or credentials, and are used only after real playback succeeds. */
class PlaybackHints {
    private data class Hint(val route: PlaybackRoute, val userAgent: String, val expires: Long)

    private val entries = LinkedHashMap<String, Hint>()

    private fun key(owner: String, file: Node) = "$owner:${file.provider}:${file.extension}"

    private fun hint(owner: String, file: Node): Hint? =
        entries[key(owner, file)]?.takeIf { it.expires > System.nanoTime() }

    @Synchronized
    fun order(owner: String, file: Node, compatible: Boolean): List<PlaybackRoute> {
        val original = PlaybackRoute.forFile(file, compatible)
        val remembered = hint(owner, file)?.route ?: return original
        // Normal playback keeps originals ahead of transcoding; explicit compatibility stays first.
        if (remembered !in original || remembered.transcode != original.first().transcode)
            return original
        return listOf(remembered) + original.filter { it != remembered }
    }

    @Synchronized
    fun userAgent(owner: String, file: Node, route: PlaybackRoute): String? =
        hint(owner, file)?.takeIf { it.route == route }?.userAgent

    @Synchronized
    fun remember(owner: String, file: Node, route: PlaybackRoute, userAgent: String) {
        if (owner.isBlank() || file.provider != "baidu") return
        while (entries.size >= 64) entries.remove(entries.keys.first())
        entries[key(owner, file)] =
            Hint(route, userAgent, System.nanoTime() + 30L * 60 * 1_000_000_000)
    }

    @Synchronized
    fun forget(owner: String, file: Node) {
        entries.remove(key(owner, file))
    }
}
