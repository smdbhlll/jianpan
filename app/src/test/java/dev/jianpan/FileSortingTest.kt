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
}
