package dev.jianpan.core

fun sortedNodes(
    files: List<Node>,
    sort: Int,
    descending: Boolean,
    filter: Int = 0,
    foldersFirst: Boolean = true,
): List<Node> {
    val shown =
        if (filter == 0) files
        else
            files.filter {
                when (filter) {
                    1 -> !it.directory && it.video
                    2 -> !it.directory && it.audio
                    3 -> !it.directory && it.image
                    else -> !it.directory && !it.video && !it.audio && !it.image
                }
            }
    val comparator =
        when (sort) {
            1 -> compareBy<Node> { it.modified }.thenBy { it.name }
            2 -> compareBy<Node> { it.size }.thenBy { it.name }
            else -> Comparator<Node> { a, b -> a.name.compareTo(b.name, ignoreCase = true) }
        }
    val ordered = if (descending) comparator.reversed() else comparator
    return shown.sortedWith(
        if (foldersFirst) compareByDescending<Node> { it.directory }.then(ordered) else ordered
    )
}
