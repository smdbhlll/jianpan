package dev.jianpan.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jianpan.CloudApp
import dev.jianpan.core.*
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import org.json.JSONObject

data class VideoDimensions(val width: Int, val height: Int) {
    val landscape
        get() = width > height

    fun json() = JSONObject().put("width", width).put("height", height).toString()
}

data class PreparedPlayback(
    val source: MediaSource,
    val route: PlaybackRoute,
    val dimensions: VideoDimensions?,
) {
    fun json() =
        JSONObject()
            .put("url", source.url)
            .put("mime", source.mime)
            .put("userAgent", source.userAgent)
            .put("referer", source.referer)
            .put("route", route.name)
            .put("width", dimensions?.width ?: 0)
            .put("height", dimensions?.height ?: 0)
            .toString()
}

/** Resolve and inspect video tracks before opening the full-screen loading window. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object PlaybackPreparation {
    suspend fun prepare(app: CloudApp, node: Node, compatible: Boolean): PreparedPlayback {
        val http =
            app.http
                .newBuilder()
                .callTimeout(18, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .build()
        val routes = PlaybackRoute.forFile(node, compatible)
        val choice =
            runInterruptible(Dispatchers.IO) {
                PlaybackResolver(http).resolve(routes) {
                    app.api.withClient(http).playbackSource(node, it)
                }
            }
        val key = fileCacheKey(app.session.accountId(), "video-dimensions", node)
        val known =
            runInterruptible(Dispatchers.IO) {
                app.cache.read(key)?.let { bytes ->
                    runCatching {
                        val j = JSONObject(String(bytes, Charsets.UTF_8))
                        VideoDimensions(j.getInt("width"), j.getInt("height")).takeIf {
                            it.width > 0 && it.height > 0
                        }
                    }
                        .getOrNull()
                }
            }
        val dimensions =
            if (!node.video) null
            else
                known
                    ?: try {
                        dimensions(app, http, choice.source)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A provider can omit metadata; selected track metadata remains the
                        // fallback.
                        null
                    }
        if (dimensions != null)
            runInterruptible(Dispatchers.IO) {
                app.cache.write(key, dimensions.json().toByteArray())
            }
        return PreparedPlayback(choice.source, routes[choice.index], dimensions)
    }

    suspend fun dimensions(
        context: Context,
        http: OkHttpClient,
        source: MediaSource,
    ): VideoDimensions? =
        runInterruptible(Dispatchers.IO) {
            val data =
                OkHttpDataSource.Factory(http)
                    .setUserAgent(source.userAgent)
                    .setDefaultRequestProperties(mapOf("Referer" to source.referer))
            val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, data))
            val item = MediaItem.Builder().setUri(source.url).setMimeType(source.mime).build()
            MetadataRetriever.Builder(context, item).setMediaSourceFactory(factory).build().use {
                retriever ->
                val tracks = retriever.retrieveTrackGroups().get(8, TimeUnit.SECONDS)
                for (i in 0 until tracks.length) for (j in 0 until tracks[i].length) {
                    val format = tracks[i].getFormat(j)
                    if (format.width > 0 && format.height > 0) {
                        val rotated = format.rotationDegrees == 90 || format.rotationDegrees == 270
                        val width = (format.width * format.pixelWidthHeightRatio).roundToInt()
                        return@runInterruptible if (rotated) VideoDimensions(format.height, width)
                        else VideoDimensions(width, format.height)
                    }
                }
                null
            }
        }
}
