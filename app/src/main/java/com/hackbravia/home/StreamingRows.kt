package com.hackbravia.home

/** Group real playback records by installed owner, not inferred titles. */
internal object StreamingRows {
    data class Platform(val id: String, val title: String, val packages: Set<String>, val labels: Set<String> = emptySet()) {
        fun matches(owner: String, label: String): Boolean = owner in packages || labels.any { label.trim().equals(it, ignoreCase = true) }
    }
    val platforms = listOf(
        Platform("netflix", "Netflix", setOf("com.netflix.ninja", "com.netflix.mediaclient")),
        Platform("movistar", "Movistar+", setOf("com.movistarplus.androidtv", "es.plus.yomvi"), setOf("Movistar+", "Movistar Plus+", "Movistar Plus")),
        Platform("dflix", "DFlix", setOf("es.local.netflix.tv")),
        Platform("prime", "Prime Video", setOf("com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient")),
        Platform("disney", "Disney+", setOf("com.disney.disneyplus")),
        Platform("max", "HBO Max", setOf("com.wbd.stream", "com.hbo.hbonow", "com.hbo.hbomax")),
        Platform("apple", "Apple TV", setOf("com.apple.atve.androidtv.appletv")),
        Platform("youtube", "YouTube", setOf("com.google.android.youtube.tv")),
        Platform("sky", "SkyShowtime", setOf("com.skyshowtime.skyshowtime.google")),
        Platform("crunchyroll", "Crunchyroll", setOf("com.crunchyroll.crunchyroid")),
        Platform("dazn", "DAZN", setOf("com.dazn")),
        Platform("plex", "Plex", setOf("com.plexapp.android")),
        Platform("kodi", "Kodi", setOf("org.xbmc.kodi")),
        Platform("jellyfin", "Jellyfin", setOf("org.jellyfin.androidtv")),
        Platform("rtve", "RTVE Play", setOf("rtve.tablet.android", "com.rtve.androidtv"), setOf("RTVE Play")),
        Platform("atres", "Atresplayer", setOf("com.a3.sgt"), setOf("atresplayer", "ATRESplayer")),
        Platform("mitele", "Mitele", setOf("com.mitelelite"), setOf("Mitele"))
    )
    fun <T> forOwners(items: List<T>, owners: Set<String>, owner: (T) -> String,
                      played: (T) -> Long, limit: Int): List<T> = items.filter { owner(it) in owners }
        .sortedByDescending(played).take(limit)
}
