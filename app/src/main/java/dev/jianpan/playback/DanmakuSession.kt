package dev.jianpan.playback

import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.*
import dev.jianpan.CloudApp
import dev.jianpan.core.Node
import dev.jianpan.core.cloudIo
import dev.jianpan.core.playbackProgressKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class DanmakuStyle(
    val portraitArea: Int = 30,
    val landscapeArea: Int = 50,
    val opacity: Int = 85,
    val font: Int = 100,
    val speed: Int = 100,
    val nicknames: Boolean = false,
    val outline: Boolean = true,
    val avoidOverlap: Boolean = true,
    val inPip: Boolean = false,
) {
    fun area(portrait: Boolean) = if (portrait) portraitArea else landscapeArea
}

internal class DanmakuSession(
    private val app: CloudApp,
    private val scope: CoroutineScope,
    private val owner: String,
    private val prefs: SharedPreferences,
) {
    private var video: Node? = null
    private var offsetKey: String? = null
    private var job: Job? = null
    var manualUri: Uri? = null
        private set
    var comments by mutableStateOf(emptyList<Danmaku>(), referentialEqualityPolicy())
        private set
    var status by mutableStateOf("")
        private set
    var offsetMs by mutableLongStateOf(0)
        private set
    var enabled by mutableStateOf(prefs.getBoolean("enabled", true))
        private set
    var automatic by mutableStateOf(prefs.getBoolean("auto", true))
        private set
    var style by mutableStateOf(DanmakuStyle(
        portraitArea = prefs.getInt("portraitArea", 30),
        landscapeArea = prefs.getInt("landscapeArea", 50),
        opacity = prefs.getInt("opacity", 85),
        font = prefs.getInt("font", 100),
        speed = prefs.getInt("speed", 100),
        nicknames = prefs.getBoolean("nicknames", false),
        outline = prefs.getBoolean("outline", true),
        avoidOverlap = prefs.getBoolean("avoidOverlap", true),
        inPip = prefs.getBoolean("inPip", false),
    ))
        private set

    fun changeStyle(value: DanmakuStyle) {
        if (style == value) return
        style = value
        prefs.edit().putInt("portraitArea", value.portraitArea)
            .putInt("landscapeArea", value.landscapeArea)
            .putInt("opacity", value.opacity).putInt("font", value.font).putInt("speed", value.speed)
            .putBoolean("nicknames", value.nicknames).putBoolean("outline", value.outline)
            .putBoolean("avoidOverlap", value.avoidOverlap).putBoolean("inPip", value.inPip).apply()
    }

    fun changeOffset(ms: Long) {
        offsetMs = ms
        offsetKey?.let { prefs.edit().putLong(it, ms).apply() }
    }

    fun select(node: Node?, uri: Uri? = null) {
        job?.cancel()
        video = node
        comments = emptyList()
        manualUri = uri
        status = if (automatic) "等待加载" else "自动加载已关闭"
        offsetKey = node?.takeIf { owner.isNotBlank() }?.let { playbackProgressKey(owner, it) }
        offsetMs = offsetKey?.let { prefs.getLong(it, 0) } ?: 0
        if (enabled && (uri != null || automatic)) load(uri)
    }

    fun show(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
        if (value && comments.isEmpty() && job?.isActive != true && (automatic || manualUri != null)) {
            load(manualUri)
        }
    }

    fun autoLoad(value: Boolean) {
        automatic = value
        prefs.edit().putBoolean("auto", value).apply()
        if (manualUri == null && comments.isEmpty()) {
            if (value && enabled) load() else if (!value) {
                job?.cancel()
                status = "自动加载已关闭"
            }
        }
    }

    fun reset() {
        changeStyle(DanmakuStyle())
        changeOffset(0)
        autoLoad(true)
        show(true)
    }

    fun load(uri: Uri? = null, refresh: Boolean = false) {
        val current = video
        val drive = if (uri == null) app.linkedDrive(app.profile) else null
        if (uri == null && (current == null || drive?.owner != owner || drive.profile.provider.id != current.provider)) {
            status = "请选择本地 XML 文件"
            return
        }
        job?.cancel()
        status = "正在加载弹幕…"
        job = scope.launch {
            try {
                val result = cloudIo {
                    if (uri != null) app.localDanmaku(uri)
                    else app.cloudDanmaku(requireNotNull(drive), requireNotNull(current), refresh)
                }
                if (drive != null && (!drive.valid() || app.profile.id != drive.profile.id)) return@launch
                if (result.isEmpty()) {
                    status = "未找到同名 XML"
                    return@launch
                }
                comments = result
                manualUri = uri
                val source = if (uri == null) "同名 XML" else "本地 XML"
                status = "$source · ${result.size} 条"
                if (uri != null || refresh) show(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = if (e is IllegalStateException) e.message ?: "弹幕加载失败" else "弹幕加载失败，请检查文件或重试"
            }
        }
    }
}
