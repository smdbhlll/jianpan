package dev.jianpan.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player

/** Attached to the service, so background/audio-only playback is recorded too. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackRecorder(private val player: Player, private val history: PlaybackHistory) :
    Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val tick =
        object : Runnable {
            override fun run() {
                if (player.isPlaying) capture(false)
                handler.postDelayed(this, 10_000)
            }
        }

    init {
        player.addListener(this)
        handler.postDelayed(tick, 10_000)
    }

    private fun session(item: androidx.media3.common.MediaItem?) =
        item.musicTrack?.let { history.open(it.owner, it.node) }
            ?: history.get(item?.requestMetadata?.extras?.getString("historyId"))

    private fun capture(force: Boolean) {
        if (player.playbackState == Player.STATE_IDLE || player.duration <= 0) return
        session(player.currentMediaItem)
            ?.record(
                player.currentPosition,
                player.duration,
                player.playbackState == Player.STATE_ENDED,
                force,
            )
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (
            events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) && !player.playWhenReady ||
                player.playbackState == Player.STATE_ENDED
        )
            capture(true)
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) capture(true)
    }

    fun close() {
        capture(true)
        handler.removeCallbacks(tick)
        player.removeListener(this)
    }
}
