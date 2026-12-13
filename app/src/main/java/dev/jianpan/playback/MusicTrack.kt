package dev.jianpan.playback

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import dev.jianpan.CloudApp
import dev.jianpan.core.MediaCallFactory
import dev.jianpan.core.MediaSource
import dev.jianpan.core.Node
import dev.jianpan.core.PlaybackResolver
import java.io.IOException
import java.util.concurrent.TimeUnit

internal val MediaItem?.musicTrack: MusicTrack?
    get() = this?.localConfiguration?.tag as? MusicTrack

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class MusicTrack(val owner: String, private val profile: String, val node: Node) {
    fun belongsTo(app: CloudApp) =
        app.profile.id == profile && app.session.accountId() == owner && app.profile.provider.id == node.provider

    fun item(id: String): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri("cloud-music://track/$id")
        .setTag(this)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setTitle(node.name)
                .setArtworkUri(node.thumbnail.takeIf { it.isNotBlank() }?.let(Uri::parse))
                .build()
        )
        .build()

    fun source(app: CloudApp, item: MediaItem) = ProgressiveMediaSource.Factory(
        DataSource.Factory {
            val client = app.http
            var resolved: MediaSource? = null
            var refreshAt = 0L
            val upstream = OkHttpDataSource.Factory { request ->
                MediaCallFactory(client, resolved?.mediaAuth).newCall(request)
            }.createDataSource()
            ResolvingDataSource(upstream) { spec ->
                if (!belongsTo(app)) throw IOException("账号已切换，请重新打开文件")
                val source = resolved?.takeIf { SystemClock.elapsedRealtime() < refreshAt } ?: resolve(app).also {
                    resolved = it
                    refreshAt = SystemClock.elapsedRealtime() + 60_000
                }
                if (!belongsTo(app)) throw IOException("账号已切换，请重新打开文件")
                spec.withUri(Uri.parse(source.url)).withAdditionalHeaders(
                    mapOf("User-Agent" to source.userAgent, "Referer" to source.referer)
                )
            }
        }
    ).createMediaSource(item)

    private fun resolve(app: CloudApp): MediaSource {
        val client = app.http.newBuilder().callTimeout(15, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
        val api = app.api.withClient(client)
        val routes = app.playbackHints.order(owner, node, false)
        val choice = PlaybackResolver(client).resolve(routes) { route ->
            if (!belongsTo(app)) throw IOException("账号已切换，请重新打开文件")
            val candidate = api.playbackSource(node, route)
            val preferred = app.playbackHints.userAgent(owner, node, route)
            if (preferred != null && !candidate.fixedUserAgent) candidate.copy(userAgent = preferred) else candidate
        }
        return choice.source
    }
}

internal fun Player.playMusic(app: CloudApp, queue: BrowsePlaybackQueue, index: Int) {
    val selected = queue.items[index]
    val current = currentMediaItem.musicTrack
    if (current?.belongsTo(app) == true && current.node.path == selected.path && current.node.id == selected.id &&
        playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) return

    pause()
    if (current == null) {
        repeatMode = Player.REPEAT_MODE_OFF
        shuffleModeEnabled = false
        setPlaybackSpeed(1f)
        volume = 1f
    }
    val items = queue.items.mapIndexed { position, node ->
        MusicTrack(queue.owner, queue.profile, node).item("${queue.token}/$position")
    }
    val start = app.playbackHistory.read(queue.owner, selected)?.resumePosition() ?: 0L
    setMediaItems(items, index, start)
    prepare()
    play()
}
