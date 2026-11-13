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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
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
    val decoder: String = "尚未初始化",
    val input: String = "等待视频轨道",
    val mapping: String = "原生输出",
    val rendered: Boolean = false,
    val codecError: String = "",
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object VideoDiagnostics {
    val state = MutableStateFlow(VideoDiagnosticState())

    fun reset() {
        state.value = VideoDiagnosticState()
    }

    fun screenTypes(context: Context): IntArray = runCatching {
        context
            .getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
            ?.hdrCapabilities
            ?.supportedHdrTypes ?: intArrayOf()
    }
        .getOrDefault(intArrayOf())

    fun describe(context: Context, mode: HdrMode): String {
        val current = state.value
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
        val dv = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS)
                .codecInfos
                .filter {
                    !it.isEncoder &&
                        it.supportedTypes.any { type ->
                            type.equals(MimeTypes.VIDEO_DOLBY_VISION, true)
                        }
                }
                .joinToString { it.name }
        }
            .getOrDefault("")
            .ifBlank { "系统未报告 DV 解码器" }
        return "实际解码器：${current.decoder}\n片源：${current.input}\n屏幕：$screen\nDV 解码器：$dv\n输出模式：${mode.label}\n映射状态：${current.mapping}\n首帧：${if (current.rendered) "已呈现" else "未呈现"}" +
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
class HdrRenderersFactory(context: Context, private val mode: HdrMode) :
    DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        // Some vendor codecs fail with asynchronous queueing, especially on newer Android builds.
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
            )
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class HdrVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val context: Context,
    private val mode: HdrMode,
) : MediaCodecVideoRenderer(builder) {
    private var requested = false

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
        VideoDiagnostics.state.update {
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
            VideoDiagnostics.state.update {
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
