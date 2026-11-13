package dev.jianpan.core

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

enum class MagnetSortMode(val label: String) {
    RELEVANCE("综合"),
    NEWEST("最新优先"),
    SIZE_DESCENDING("大小降序"),
    SIZE_ASCENDING("大小升序"),
}

enum class MagnetDateRange(val label: String, val days: Long?) {
    ALL("日期不限", null),
    LAST_7_DAYS("7 天内", 7),
    LAST_30_DAYS("30 天内", 30),
    LAST_YEAR("1 年内", 365),
}

enum class MagnetSizeRange(val label: String, val min: Long?, val max: Long?) {
    ALL("大小不限", null, null),
    UNDER_1_GB("1 GB 以下", null, 1L shl 30),
    GB_1_TO_5("1–5 GB", 1L shl 30, 5L shl 30),
    GB_5_TO_20("5–20 GB", 5L shl 30, 20L shl 30),
    OVER_20_GB("20 GB 及以上", 20L shl 30, null),
}

fun filterMagnetResults(
    results: List<MagnetResult>,
    sort: MagnetSortMode,
    date: MagnetDateRange,
    size: MagnetSizeRange,
    now: Long = System.currentTimeMillis() / 1000,
): List<MagnetResult> {
    val since = date.days?.let { now - it * 86400 }
    val filtered = results.filter { item ->
        (since == null || item.dateEpochSeconds?.let { it >= since } == true) &&
            (size.min == null || item.sizeBytes?.let { it >= size.min } == true) &&
            (size.max == null || item.sizeBytes?.let { it < size.max } == true)
    }
    return when (sort) {
        MagnetSortMode.RELEVANCE -> filtered
        MagnetSortMode.NEWEST ->
            filtered.sortedByDescending { it.dateEpochSeconds ?: Long.MIN_VALUE }
        MagnetSortMode.SIZE_DESCENDING ->
            filtered.sortedByDescending { it.sizeBytes ?: Long.MIN_VALUE }
        MagnetSortMode.SIZE_ASCENDING ->
            filtered.sortedWith(
                compareBy<MagnetResult> { it.sizeBytes == null }.thenBy { it.sizeBytes }
            )
    }
}

internal fun parseMagnetSize(raw: String): Long? = runCatching {
    val match =
        Regex("""^\s*([0-9]+(?:\.[0-9]+)?)\s*([KMGTPE]?I?B|字节)?\s*$""", RegexOption.IGNORE_CASE)
            .matchEntire(raw.replace(",", "")) ?: return null
    val unit = match.groupValues[2].uppercase(Locale.ROOT)
    val power =
        when (unit.firstOrNull()) {
            'K' -> 1
            'M' -> 2
            'G' -> 3
            'T' -> 4
            'P' -> 5
            'E' -> 6
            else -> 0
        }
    // Match the binary size ranges and the cloud UI's existing GB display.
    val whole =
        BigDecimal(match.groupValues[1]).multiply(BigDecimal(1024).pow(power)).toBigInteger()
    if (whole.bitLength() > 63) return null
    whole.toLong()
}
    .getOrNull()

internal fun parseMagnetDate(raw: String): Long? {
    val normalized = raw.trim().replace('/', '-')
    return runCatching {
        LocalDateTime.parse(
                normalized,
                DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]")
                    .withResolverStyle(ResolverStyle.STRICT),
            )
            .toEpochSecond(ZoneOffset.UTC)
    }
        .getOrNull()
        ?: runCatching {
            LocalDate.parse(normalized).atStartOfDay().toEpochSecond(ZoneOffset.UTC)
        }
            .getOrNull()
}
