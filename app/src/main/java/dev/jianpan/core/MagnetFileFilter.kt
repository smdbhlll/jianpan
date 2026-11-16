package dev.jianpan.core

import com.google.re2j.Pattern
import java.math.BigDecimal
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

enum class MagnetFileType(val label: String, val extensions: Set<String>) {
    VIDEO(
        "视频",
        setOf(
            "mp4",
            "mkv",
            "avi",
            "mov",
            "ts",
            "m2ts",
            "webm",
            "flv",
            "wmv",
            "m4v",
            "mpg",
            "mpeg",
            "vob",
            "3gp",
        ),
    ),
    AUDIO("音频", setOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "opus", "ape", "wma")),
    SUBTITLE("字幕", setOf("srt", "ass", "ssa", "vtt", "sub", "idx", "sup", "lrc")),
    IMAGE("图片", setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif", "tif", "tiff")),
    DOCUMENT(
        "文档",
        setOf(
            "txt",
            "pdf",
            "epub",
            "mobi",
            "doc",
            "docx",
            "xls",
            "xlsx",
            "ppt",
            "pptx",
            "md",
            "nfo",
            "html",
        ),
    ),
    ARCHIVE("压缩包", setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso")),
    OTHER("其他", emptySet());

    companion object {
        fun of(extension: String) = entries.firstOrNull { extension in it.extensions } ?: OTHER
    }
}

data class TorrentEntry(
    val index: Int,
    val path: String,
    val size: Long,
    val padding: Boolean = false,
) {
    val name
        get() = path.substringAfterLast('/')

    val extension
        get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

data class TorrentManifest(val hash: String, val name: String, val files: List<TorrentEntry>)

data class MagnetFileFilter(
    val enabled: Boolean = false,
    val include: String = "",
    val exclude: String = "",
    val regex: String = "",
    val excludeRegex: Boolean = false,
    val min: String = "",
    val max: String = "",
    val unit: String = "MB",
    val types: Set<MagnetFileType> = emptySet(),
    val extensions: String = "",
    val beforeDownload: Boolean = false,
) {
    fun errors(): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        if (regex.length > 512) errors["regex"] = "正则表达式最多 512 个字符"
        else if (regex.isNotBlank())
            try {
                Pattern.compile(regex, Pattern.CASE_INSENSITIVE)
            } catch (_: Exception) {
                errors["regex"] = "正则表达式无效；不支持回溯引用或前后查找"
            }
        if (include.length > 2048 || exclude.length > 2048) errors["keywords"] = "关键词总长度最多 2048 个字符"
        fun checkSize(key: String, raw: String): Long? =
            try {
                size(raw)
            } catch (_: Exception) {
                errors[key] = "请输入有效的非负大小"
                null
            }
        val low = checkSize("min", min)
        val high = checkSize("max", max)
        if (low != null && high != null && low > high) errors["max"] = "最大大小不能小于最小大小"
        if (
            extensions.length > 512 ||
                extensionSet().any { !it.matches(Regex("[a-z0-9][a-z0-9_-]{0,19}")) }
        )
            errors["extensions"] = "填写扩展名，例如 mkv, mp4, srt"
        return errors
    }

    fun validate() {
        require(errors().isEmpty()) { errors().values.first() }
    }

    private fun words(value: String) =
        value.split(Regex("[,，;；\\n]+")).map { it.trim() }.filter { it.isNotEmpty() }

    fun extensionSet() =
        words(extensions.lowercase(Locale.ROOT)).map { it.removePrefix(".") }.toSet()

    private fun size(raw: String): Long? {
        if (raw.isBlank()) return null
        require(
            raw.trim().length <= 32 &&
                unit in setOf("MB", "GB") &&
                raw.trim().matches(Regex("[0-9]+(?:\\.[0-9]+)?"))
        )
        val bytes =
            BigDecimal(raw.trim())
                .multiply(BigDecimal(if (unit == "GB") 1073741824L else 1048576L))
                .toBigInteger()

        require(bytes.signum() >= 0 && bytes.bitLength() <= 63)
        return bytes.toLong()
    }

    fun select(files: List<TorrentEntry>): List<TorrentEntry> {
        if (!enabled) return files.filterNot { it.padding }
        validate()
        val includes = words(include)
        val excludes = words(exclude)
        val pattern =
            regex.takeIf { it.isNotBlank() }?.let { Pattern.compile(it, Pattern.CASE_INSENSITIVE) }
        val low = size(min)
        val high = size(max)
        val ext = extensionSet()
        return files.filter { f ->
            !f.padding &&
                (includes.isEmpty() || includes.any { f.name.contains(it, true) }) &&
                excludes.none { f.name.contains(it, true) } &&
                (pattern == null || pattern.matcher(f.name).find() != excludeRegex) &&
                (low == null || f.size >= low) &&
                (high == null || f.size <= high) &&
                (types.isEmpty() && ext.isEmpty() ||
                    MagnetFileType.of(f.extension) in types ||
                    f.extension in ext)
        }
    }

    fun json() =
        JSONObject()
            .put("enabled", enabled)
            .put("include", include)
            .put("exclude", exclude)
            .put("regex", regex)
            .put("excludeRegex", excludeRegex)
            .put("min", min)
            .put("max", max)
            .put("unit", unit)
            .put("types", JSONArray(types.map { it.name }))
            .put("extensions", extensions)
            .put("beforeDownload", beforeDownload)

    companion object {
        fun from(j: JSONObject): MagnetFileFilter {
            val types = j.optJSONArray("types") ?: JSONArray()
            return MagnetFileFilter(
                j.optBoolean("enabled"),
                j.optString("include"),
                j.optString("exclude"),
                j.optString("regex"),
                j.optBoolean("excludeRegex"),
                j.optString("min"),
                j.optString("max"),
                j.optString("unit", "MB"),
                (0 until types.length())
                    .mapNotNull { v ->
                        MagnetFileType.entries.firstOrNull { it.name == types.optString(v) }
                    }
                    .toSet(),
                j.optString("extensions"),
                j.optBoolean("beforeDownload", false),
            )
        }
    }
}
