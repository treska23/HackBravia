package com.hackbravia.home

/** Pure navigation and grid sizing rules, tested independently of Android. */
internal object HomeNavigation {
    enum class Direction { LEFT, RIGHT, UP, DOWN }
    data class Cell(val row: Int, val column: Int)

    fun columns(available: Int, preferredWidth: Int, gap: Int): Int {
        require(available > 0 && preferredWidth > 0 && gap >= 0)
        return ((available + gap) / (preferredWidth + gap)).coerceAtLeast(1)
    }
    fun cardWidth(available: Int, columns: Int, gap: Int): Int {
        require(available > 0 && columns > 0 && gap >= 0)
        return ((available - (columns - 1) * gap) / columns).coerceAtLeast(1)
    }
    fun move(sizes: List<Int>, row: Int, column: Int, direction: Direction): Cell? {
        val count = sizes.getOrNull(row) ?: return null
        if (column !in 0 until count) return null
        when (direction) {
            Direction.LEFT -> return if (column > 0) Cell(row,column-1) else null
            Direction.RIGHT -> return if (column+1 < count) Cell(row,column+1) else null
            Direction.UP, Direction.DOWN -> {
                val step = if (direction == Direction.UP) -1 else 1
                var next = row + step
                while(next in sizes.indices) {
                    if (sizes[next] > 0) return Cell(next,column.coerceAtMost(sizes[next]-1))
                    next += step
                }
                return null
            }
        }
    }
}
