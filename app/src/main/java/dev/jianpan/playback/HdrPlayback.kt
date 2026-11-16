package dev.jianpan.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.view.Display
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class HdrMode(val label: String) {
    AUTO("自动适配屏幕"),
    NATIVE("原生 HDR / 杜比视界"),
    SDR("系统 SDR 映射");

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

object HdrPolicy {
    fun requestSdr(mode: HdrMode, api: Int, hdrInput: Boolean, hdrDisplay: Boolean) =
        api >= 31 && hdrInput && (mode == HdrMode.SDR || mode == HdrMode.AUTO && !hdrDisplay)
}

data class VideoDiagnosticState(
    val sessionId: Long = 0,
    val decoder: String = "尚未初始化",
    val decoderType: String = "待确认",
    val input: String = "等待视频轨道",
    val mapping: String = "原生输出",
    val rendered: Boolean = false,
    val codecError: String = "",
    val frameRate: Float = -1f,
    val timestampFrameRate: Float = -1f,
    val outputFrameRate: Float = -1f,
    val displayRefreshRate: Float = -1f,
    val droppedFrames: Int = 0,
    val bufferedMs: Long = 0,
    val playbackState: Int = Player.STATE_IDLE,
    val isPlaying: Boolean = false,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object VideoDiagnostics {
    val state = MutableStateFlow(VideoDiagnosticState())
    private val generation = AtomicLong()
    private val dolbyDecoders by lazy {
        runCatching {
                MediaCodecList(MediaCodecList.ALL_CODECS)
                    .codecInfos
                    .filter { codec ->
                        !codec.isEncoder &&
                            codec.supportedTypes.any {
                                it.equals(MimeTypes.VIDEO_DOLBY_VISION, true)
                            }
                    }
                    .joinToString { it.name }
            }
            .getOrDefault("")
            .ifBlank { "系统未报告 DV 解码器" }
    }

    fun reset(): Long {
        val id = generation.incrementAndGet()
        state.value = VideoDiagnosticState(sessionId = id)
        return id
    }

    fun update(id: Long, change: (VideoDiagnosticState) -> VideoDiagnosticState) {
        state.update { if (generation.get() == id) change(it) else it }
    }

    fun sample(
        id: Long,
        frameRate: Float,
        droppedFrames: Int,
        bufferedMs: Long,
        playbackState: Int,
        isPlaying: Boolean,
        timestampFrameRate: Float = -1f,
        outputFrameRate: Float = -1f,
    ) {
        update(id) {
            it.copy(
                frameRate = frameRate.takeIf { fps -> fps.isFinite() && fps > 0 } ?: it.frameRate,
                timestampFrameRate = timestampFrameRate,
                outputFrameRate = outputFrameRate,
                droppedFrames = droppedFrames.coerceAtLeast(0),
                bufferedMs = bufferedMs.coerceAtLeast(0),
                playbackState = playbackState,
                isPlaying = isPlaying,
            )
        }
    }

    fun frameRateText(value: Float): String =
        if (value.isFinite() && value > 0)
            String.format(Locale.ROOT, "%.3f", value).trimEnd('0').trimEnd('.') + " fps"
        else "未报告"

    fun bufferText(value: Long): String =
        String.format(Locale.ROOT, "%.1f 秒", value.coerceAtLeast(0) / 1000.0)

    fun outputRateText(value: Float): String =
        if (value.isFinite() && value >= 0) String.format(Locale.ROOT, "%.1f fps", value) else "待采样"

    fun refreshRateText(value: Float) = frameRateText(value).replace(" fps", " Hz")

    fun decoderType(name: String): String = runCatching {
        MediaCodecList(MediaCodecList.ALL_CODECS)
            .codecInfos
            .firstOrNull { it.name == name }
            ?.let {
                when {
                    it.isHardwareAccelerated -> "硬件"
                    it.isSoftwareOnly -> "软件"
                    else -> "系统未标明"
                }
            } ?: "系统未标明"
    }
        .getOrDefault("系统未标明")

    fun playbackStateText(current: VideoDiagnosticState) =
        when (current.playbackState) {
            Player.STATE_BUFFERING -> "缓冲中"
            Player.STATE_READY -> if (current.isPlaying) "播放中" else "已就绪 / 暂停"
            Player.STATE_ENDED -> "播放结束"
            else -> "准备中"
        }

    fun screenTypes(context: Context): IntArray = runCatching {
        context
            .getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
            ?.hdrCapabilities
            ?.supportedHdrTypes ?: intArrayOf()
    }
        .getOrDefault(intArrayOf())

    fun describe(
        context: Context,
        mode: HdrMode,
        current: VideoDiagnosticState = state.value,
    ): String {
        val screen =
            screenTypes(context)
                .joinToString {
                    when (it) {
                        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                        else -> "HDR $it"
                    }
                }
                .ifBlank { "未报告 HDR 能力" }
        val dv = dolbyDecoders
        return "片源帧率：${frameRateText(current.frameRate)}\n时间戳帧率：${frameRateText(current.timestampFrameRate)}\n送显帧率：${outputRateText(current.outputFrameRate)}\n系统报告刷新率：${refreshRateText(current.displayRefreshRate)}（系统选择）\n本次播放掉帧：${current.droppedFrames} 帧\n当前缓冲：${bufferText(current.bufferedMs)}\n播放状态：${playbackStateText(current)}\n解码模式：同步队列\n实际解码器：${current.decoder}（${current.decoderType}）\n片源：${current.input}\n屏幕支持：$screen\nDV 解码器：$dv\n输出模式：${mode.label}\n映射状态：${current.mapping}\n首帧：${if (current.rendered) "已呈现" else "未呈现"}" +
            if (current.codecError.isBlank()) "" else "\n解码错误：${current.codecError}"
    }

    fun failure(error: Throwable): String {
        val codec =
            generateSequence(error) { it.cause }
                .filterIsInstance<MediaCodec.CodecException>()
                .firstOrNull()
        return codec?.diagnosticInfo.orEmpty().take(250)
    }
}

/** Keeps Dolby metadata intact. Only the system decoder is asked to perform tone mapping. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class HdrRenderersFactory(
    context: Context,
    private val mode: HdrMode,
    private val diagnosticsId: Long = VideoDiagnostics.reset(),
    private val cadence: VideoCadence = VideoCadence(),
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        // Restore the 0.7.17 codec queue policy; diagnostics only observe playback.
        forceDisableMediaCodecAsynchronousQueueing()
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            HdrVideoRenderer(
                MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(getCodecAdapterFactory())
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setEnableDecoderFallback(true)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setMaxDroppedFramesToNotify(50),
                context,
                mode,
                diagnosticsId,
                cadence,
            )
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class HdrVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val context: Context,
    private val mode: HdrMode,
    private val diagnosticsId: Long,
    private val cadence: VideoCadence,
) : MediaCodecVideoRenderer(builder) {
    private var requested = false

    override fun onProcessedOutputBuffer(presentationTimeUs: Long) {
        super.onProcessedOutputBuffer(presentationTimeUs)
        // Observe decoded timestamps even when a frame is dropped before being sent to Surface.
        cadence.frame(presentationTimeUs)
    }

    override fun getDecoderInfos(
        selector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        if (
            format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION &&
                HdrPolicy.requestSdr(
                    mode,
                    Build.VERSION.SDK_INT,
                    true,
                    VideoDiagnostics.screenTypes(context).isNotEmpty(),
                )
        ) {
            val native =
                selector.getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, requiresSecureDecoder, false)
            if (native.isNotEmpty())
                return MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, native, format)
        }
        return super.getDecoderInfos(selector, format, requiresSecureDecoder)
    }

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat {
        val result =
            super.getMediaFormat(
                format,
                codecMimeType,
                codecMaxValues,
                codecOperatingRate,
                deviceNeedsNoPostProcessWorkaround,
                tunnelingAudioSessionId,
            )
        val hdr =
            ColorInfo.isTransferHdr(format.colorInfo) ||
                format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
        requested =
            HdrPolicy.requestSdr(
                mode,
                Build.VERSION.SDK_INT,
                hdr,
                VideoDiagnostics.screenTypes(context).isNotEmpty(),
            )
        if (requested && Build.VERSION.SDK_INT >= 31)
            result.setInteger(
                MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
            )
        VideoDiagnostics.update(diagnosticsId) {
            it.copy(
                input =
                    "${format.sampleMimeType.orEmpty()} ${format.codecs.orEmpty()} · transfer=${format.colorInfo?.colorTransfer ?: -1}",
                mapping =
                    if (requested) "已请求系统 HDR / DV → SDR，等待输出"
                    else if (mode == HdrMode.SDR && hdr && Build.VERSION.SDK_INT < 31)
                        "系统版本不支持解码器 SDR 映射"
                    else "保留原生色彩与杜比信息",
                rendered = false,
                codecError = "",
            )
        }
        return result
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        super.onOutputFormatChanged(format, mediaFormat)
        val transfer =
            mediaFormat
                ?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_TRANSFER) }
                ?.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
        if (requested)
            VideoDiagnostics.update(diagnosticsId) {
                it.copy(
                    mapping =
                        when (transfer) {
                            MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "已请求映射，解码器报告 SDR 输出"
                            MediaFormat.COLOR_TRANSFER_ST2084,
                            MediaFormat.COLOR_TRANSFER_HLG -> "解码器仍报告 HDR，未确认 SDR 映射"
                            else -> "已请求系统映射，解码器未报告输出传递函数"
                        }
                )
            }
    }
}
