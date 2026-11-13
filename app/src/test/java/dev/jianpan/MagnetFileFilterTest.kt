package dev.jianpan

import dev.jianpan.core.*
import org.junit.Assert.*
import org.junit.Test

class MagnetFileFilterTest {
    private val files = TorrentMetadata.parse(TorrentFixture.torrent, TorrentFixture.hash).files

    @Test
    fun verifiedMetadataKeepsOriginalIndicesAndPaddingGaps() {
        assertEquals(listOf(0, 1, 2, 3, 4), files.map { it.index })
        assertTrue(files[1].padding)
        assertEquals("Subs/Episode01.srt", files[3].path)
        assertThrows(IllegalArgumentException::class.java) {
            TorrentMetadata.parse(TorrentFixture.torrent, "0".repeat(40))
        }
        assertEquals("0".repeat(40), magnetInfoHash("magnet:?xt=urn:btih:" + "A".repeat(32)))
    }

    @Test
    fun filteringCombinesConditionsAndExcludeWins() {
        val filter =
            MagnetFileFilter(
                true,
                include = "episode, sample",
                exclude = "SAMPLE",
                regex = "^Episode[0-9]+",
                types = setOf(MagnetFileType.VIDEO, MagnetFileType.SUBTITLE),
            )
        assertEquals(listOf(0, 3), filter.select(files).map { it.index })
        assertEquals(
            listOf(3),
            filter.copy(types = setOf(MagnetFileType.SUBTITLE)).select(files).map { it.index },
        )
        assertEquals(
            listOf(0, 3),
            filter.copy(types = emptySet(), extensions = ".MKV,srt").select(files).map { it.index },
        )
        assertEquals(
            emptyList<Int>(),
            filter.copy(excludeRegex = true).select(files).map { it.index },
        )
    }

    @Test
    fun fileSizeIsInclusivePerFileAndUnitsAreValidated() {
        val values =
            listOf(
                TorrentEntry(0, "a.mp4", 1048576),
                TorrentEntry(1, "b.mp4", 2097152),
                TorrentEntry(2, "c.mp4", 2097153),
            )
        assertEquals(
            listOf(0, 1),
            MagnetFileFilter(enabled = true, min = "1", max = "2").select(values).map { it.index },
        )
        assertEquals(
            2,
            MagnetFileFilter(enabled = true, max = "0.001953125", unit = "GB").select(values).size,
        )
        for (filter in
            listOf(
                MagnetFileFilter(min = "-1"),
                MagnetFileFilter(min = "3", max = "2"),
                MagnetFileFilter(max = "1e9"),
                MagnetFileFilter(max = "9999999999999999999999"),
            )) assertTrue(filter.errors().isNotEmpty())
    }

    @Test
    fun invalidRegexIsRejectedAndAdversarialRegexDoesNotBacktrack() {
        assertTrue(MagnetFileFilter(regex = "[").errors().containsKey("regex"))
        assertTrue(MagnetFileFilter(regex = "(?<=a)b").errors().containsKey("regex"))
        val filter = MagnetFileFilter(enabled = true, regex = "(a+)+$")
        assertTrue(filter.select(listOf(TorrentEntry(0, "a".repeat(4000) + "!", 1))).isEmpty())
    }

    @Test
    fun regexOnlySeesFilenameAndDisabledRulesDoNotFilter() {
        assertTrue(MagnetFileFilter(enabled = true, regex = "Subs").select(files).isEmpty())
        assertEquals(
            listOf(0, 2, 3, 4),
            MagnetFileFilter(enabled = false, regex = "[").select(files).map { it.index },
        )
        val filter =
            MagnetFileFilter(
                true,
                "episode",
                "sample",
                ".*mkv$",
                false,
                "1",
                "2",
                "GB",
                setOf(MagnetFileType.VIDEO),
                "srt",
            )
        assertEquals(filter, MagnetFileFilter.from(filter.json()))
    }

    @Test
    fun truncatedDuplicateAndOversizedMetadataFailClosed() {
        assertThrows(Exception::class.java) {
            TorrentMetadata.parse(
                TorrentFixture.torrent.dropLast(2).toByteArray(),
                TorrentFixture.hash,
            )
        }
        assertThrows(Exception::class.java) {
            TorrentMetadata.parse(ByteArray(4 * 1024 * 1024 + 1), TorrentFixture.hash)
        }
        assertThrows(Exception::class.java) {
            TorrentMetadata.parse("d4:infode4:infodee".toByteArray(), TorrentFixture.hash)
        }
    }
}
