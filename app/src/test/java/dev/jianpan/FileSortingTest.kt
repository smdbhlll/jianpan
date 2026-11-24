package dev.jianpan

import dev.jianpan.core.Node
import dev.jianpan.core.sortedNodes
import org.junit.Assert.*
import org.junit.Test

class FileSortingTest {
    private val files =
        listOf(
            Node(1, "/b", "b", false, 50, 20),
            Node(2, "/A", "A", false, 10, 30),
            Node(3, "/c", "c", false, 30, 10),
            Node(4, "/z", "z", true),
            Node(5, "/d", "d", true),
        )

    @Test
    fun everyDirectionKeepsFoldersFirstAndReversesFileOrder() {
        listOf(listOf("A", "b", "c"), listOf("c", "b", "A"), listOf("A", "c", "b"))
            .forEachIndexed { sort, order ->
                val ascending = sortedNodes(files, sort, false)
                val descending = sortedNodes(files, sort, true)
                assertEquals(listOf("d", "z"), ascending.take(2).map { it.name })
                assertEquals(listOf("z", "d"), descending.take(2).map { it.name })
                assertEquals(order, ascending.drop(2).map { it.name })
                assertEquals(order.reversed(), descending.drop(2).map { it.name })
            }
    }

    @Test
    fun disablingFoldersFirstMixesFilesAndFoldersForEveryFieldAndDirection() {
        val mixed =
            listOf(
                Node(1, "/a", "a", false, 20, 30),
                Node(2, "/b", "b", true, 40, 10),
                Node(3, "/c", "c", false, 10, 40),
                Node(4, "/d", "d", true, 30, 20),
            )
        listOf(listOf("a", "b", "c", "d"), listOf("b", "d", "a", "c"), listOf("c", "a", "d", "b"))
            .forEachIndexed { sort, names ->
                assertEquals(
                    names,
                    sortedNodes(mixed, sort, false, foldersFirst = false).map { it.name },
                )
                assertEquals(
                    names.reversed(),
                    sortedNodes(mixed, sort, true, foldersFirst = false).map { it.name },
                )
                assertTrue(sortedNodes(mixed, sort, false).take(2).all { it.directory })
                assertTrue(sortedNodes(mixed, sort, true).take(2).all { it.directory })
            }
    }

    @Test
    fun fileTypeFilteringStillExcludesFoldersWhenFolderPriorityIsDisabled() {
        val mixed =
            listOf(
                Node(1, "/folder.mp4", "folder.mp4", true),
                Node(2, "/a.txt", "a.txt", false),
                Node(3, "/b.mp4", "b.mp4", false),
            )
        for (enabled in listOf(true, false)) assertEquals(
            listOf("b.mp4"),
            sortedNodes(mixed, 0, false, 1, enabled).map { it.name },
        )
    }
}
