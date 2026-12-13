package dev.jianpan.playback

import dev.jianpan.core.Node
import java.util.UUID

/** Keep the visible sort/filter order without putting a directory's metadata into an Intent. */
internal data class BrowsePlaybackQueue(
    val owner: String,
    val profile: String,
    val items: List<Node>,
    val token: String = UUID.randomUUID().toString(),
) {
    companion object {
        fun capture(
            owner: String,
            profile: String,
            visible: List<Node>,
            current: Node,
        ): BrowsePlaybackQueue {
            val playable =
                visible
                    .filter {
                        !it.directory &&
                            it.provider == current.provider &&
                            (if (current.video) it.video else it.audio && !it.video)
                    }
                    .distinctBy { it.path }
            return BrowsePlaybackQueue(
                owner,
                profile,
                if (playable.any { it.path == current.path }) playable else listOf(current),
            )
        }
    }
}
