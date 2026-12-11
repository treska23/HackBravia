package com.hackbravia.home

fun main() {
    data class Sample(val owner: String, val title: String, val timestamp: Long)
    val items = listOf(Sample("com.netflix.ninja", "A", 1), Sample("es.local.netflix.tv", "B", 3),
        Sample("com.netflix.ninja", "C", 2), Sample("com.movistarplus.androidtv", "D", 4))
    fun select(owners: Set<String>, limit: Int = 8) = StreamingRows.forOwners(items, owners, { it.owner }, { it.timestamp }, limit)
    check(select(setOf("com.netflix.ninja")).map { it.title } == listOf("C", "A"))
    check(select(setOf("es.local.netflix.tv")).single().title == "B")
    check(select(setOf("com.movistarplus.androidtv")).single().title == "D")
    check(select(setOf("missing")).isEmpty())
    check(select(setOf("com.netflix.ninja"), 1).single().title == "C")
    check(StreamingRows.platforms.single { it.id == "dflix" }.matches("es.local.netflix.tv", "D Flix TV"))
    check(!StreamingRows.platforms.single { it.id == "netflix" }.matches("es.local.netflix.tv", "DFlix"))
    check(StreamingRows.platforms.single { it.id == "movistar" }.matches("other.package", "Movistar Plus+"))
    check(StreamingRows.platforms.none { it.matches("com.spotify.tv.android", "Spotify") })
    println("OK: 9 checks of platform separation, ordering, limits and empty rows")
}
