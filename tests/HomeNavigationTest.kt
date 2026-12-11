package com.hackbravia.home

fun main() {
    val directions = HomeNavigation.Direction.values()
    var checked = 0
    fun expect(condition: Boolean) { check(condition); checked++ }
    for (available in listOf(480, 720, 848, 1280, 1920, 3840)) {
        val columns=HomeNavigation.columns(available,142,9)
        val width=HomeNavigation.cardWidth(available,columns,9)
        expect(columns*width+(columns-1)*9<=available)
        for (apps in 1..40) {
            val grid=(0 until apps).chunked(columns).map { it.size }
            expect(grid.sum()==apps && grid.all { it<=columns })
            // Hero, wrapped apps, empty/in-flight sections, and lower content rows.
            val rows=listOf(1)+grid+listOf(0,0,9,1,1,0,2)
            for (r in rows.indices) for (c in 0 until rows[r]) for (dir in directions) {
                val result=HomeNavigation.move(rows,r,c,dir)
                if (result!=null) {
                    expect(result.row in rows.indices && result.column in 0 until rows[result.row])
                    when(dir){
                        HomeNavigation.Direction.LEFT -> expect(result==HomeNavigation.Cell(r,c-1))
                        HomeNavigation.Direction.RIGHT -> expect(result==HomeNavigation.Cell(r,c+1))
                        HomeNavigation.Direction.UP -> expect(result.row<r && result.column==minOf(c,rows[result.row]-1))
                        HomeNavigation.Direction.DOWN -> expect(result.row>r && result.column==minOf(c,rows[result.row]-1))
                    }
                } else {
                    when(dir){
                        HomeNavigation.Direction.LEFT -> expect(c==0)
                        HomeNavigation.Direction.RIGHT -> expect(c==rows[r]-1)
                        HomeNavigation.Direction.UP -> expect(rows.take(r).all{it==0})
                        HomeNavigation.Direction.DOWN -> expect(rows.drop(r+1).all{it==0})
                    }
                }
            }
        }
    }
    expect(HomeNavigation.move(listOf(1,6,3,0,2),1,5,HomeNavigation.Direction.DOWN)==HomeNavigation.Cell(2,2))
    expect(HomeNavigation.move(listOf(1,6,3,0,2),2,2,HomeNavigation.Direction.DOWN)==HomeNavigation.Cell(4,1))
    expect(HomeNavigation.move(listOf(1,0,2),1,0,HomeNavigation.Direction.DOWN)==null)
    expect(HomeNavigation.move(listOf(1,0,2),-1,0,HomeNavigation.Direction.DOWN)==null)
    println("OK: $checked assertions; app wrapping, all directions, empty rows and boundaries.")
}
