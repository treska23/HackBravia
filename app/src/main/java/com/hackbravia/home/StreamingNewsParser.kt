package com.hackbravia.home

import java.time.LocalDate
import java.util.Locale

/** Public timeline records, not playback history or original theatrical release dates. */
internal data class StreamingNewsItem(
    val id: String, val title: String, val provider: String, val platform: String,
    val kind: String, val date: String, val url: String, val poster: String?,
    val newEpisodes: Int = 0, val subscription: Boolean = false
)

internal object StreamingNewsParser {
    // Extract the JSON object without executing any scripts or using a WebView.
    fun extractState(html: String): String? {
        val marker = Regex("(?:window\\s*\\.\\s*)?__APOLLO_STATE__\\s*=\\s*")
        for (match in marker.findAll(html)) {
            val start = match.range.last + 1
            if (html.getOrNull(start) != '{') continue
            var depth = 0; var quoted = false; var escaped = false
            for (i in start until html.length) {
                val c = html[i]
                if (quoted) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') quoted = false
                } else when(c) {
                    '"' -> quoted = true
                    '{' -> depth++
                    '}' -> { depth--; if (depth == 0) return html.substring(start, i + 1) }
                }
            }
        }
        return null
    }

    private val nuxtData = Regex("""<script\b[^>]*\bid\s*=\s*["']__NUXT_DATA__["'][^>]*>(.*?)</script\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun extractNuxt(html: String): String? = nuxtData.find(html)?.groupValues?.get(1)

    fun nuxtApollo(payload: List<Any?>): Map<String, Any?>? {
        if (payload.size !in 4..100_000) return null
        fun indexed(reference: Any?) = (reference as? Number)?.toInt()?.let(payload::getOrNull)
        fun unwrap(value: Any?): Any? {
            val wrapper = value as? List<*> ?: return value
            return when (wrapper.firstOrNull()) {
                "Reactive", "ShallowReactive", "Ref", "ShallowRef" -> indexed(wrapper.getOrNull(1))
                else -> value
            }
        }
        val root = obj(unwrap(payload.first())) ?: return null
        val data = obj(unwrap(indexed(root["data"]))) ?: return null
        val apolloRef = data["apollo:default"] ?: return null
        val resolved = mutableMapOf<Int, Any?>()
        val visiting = mutableSetOf<Int>()
        fun decode(reference: Any?, depth: Int): Any? {
            val index = (reference as? Number)?.toInt() ?: return null
            if (index !in payload.indices || depth > 64) return null
            if (resolved.containsKey(index)) return resolved[index]
            if (!visiting.add(index)) return null
            val node = when (val encoded = payload[index]) {
                is Map<*, *> -> encoded.entries.associate { (key, value) -> key.toString() to decode(value, depth + 1) }
                is List<*> -> when (encoded.firstOrNull()) {
                    "Reactive", "ShallowReactive", "Ref", "ShallowRef" -> decode(encoded.getOrNull(1), depth + 1)
                    else -> encoded.map { decode(it, depth + 1) }
                }
                else -> encoded
            }
            visiting.remove(index)
            resolved[index] = node
            return node
        }
        return obj(decode(apolloRef, 0))?.takeIf { it["ROOT_QUERY"] is Map<*, *> }
    }

    @Suppress("UNCHECKED_CAST")
    private fun obj(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>
    private fun Map<String, Any?>.text(key: String) = (get(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
    private fun Map<String, Any?>.field(name: String): Any? = get(name) ?: entries.firstOrNull { it.key.startsWith("$name(") }?.value
    private fun Map<String, Any?>.number(key: String) = (get(key) as? Number)?.toInt() ?: 0

    // Provider labels come from the source; only recognised subscription services are used.
    // Avoid similarly named paid channels and Amazon Video rental offers.
    fun platform(code: String, name: String?): String? {
        val n = name.orEmpty().lowercase(Locale.ROOT).replace(" ", "")
        if (n.contains("amazonchannel") || n.contains("channel") || n.contains("ficcióntotal")) return null
        return when {
            code == "nfx" || n == "netflix" -> "netflix"
            n in setOf("movistarplus+", "movistarplus", "movistar+", "movistarplus+lite") -> "movistar"
            code == "azp" || n in setOf("amazonprimevideo", "primevideo") -> "prime"
            code == "dnp" || n in setOf("disney+", "disneyplus") -> "disney"
            n in setOf("max", "hbomax", "hboespaña") -> "max"
            n in setOf("appletv+", "appletvplus", "appletv") && code != "itu" -> "apple"
            code == "fil" || n == "filmin" -> "filmin"
            n == "skyshowtime" -> "sky"
            n == "crunchyroll" -> "crunchyroll"
            code == "rtv" || n == "rtveplay" -> "rtve"
            code == "atr" || n == "atresplayer" -> "atres"
            n == "mubi" -> "mubi"
            else -> null
        }
    }
    private fun safePath(path: String?): String? = path?.takeIf {
        it.startsWith("/es/pelicula/") || it.startsWith("/es/serie/")
    }?.takeIf { it.length <= 512 && !it.contains('\\') && !it.contains('?') && !it.contains('#') && !it.any(Char::isISOControl) }
    private fun art(raw: String?): String? {
        val s = raw?.replace("{profile}", "s332")?.replace("{format}", "jpg") ?: return null
        return when {
            s.startsWith("https://images.justwatch.com/") -> s
            s.startsWith("/poster/") -> "https://images.justwatch.com$s"
            else -> null
        }?.takeIf { it.length < 1024 && !it.contains('{') && !it.contains('}') }
    }

    fun parse(state: Map<String, Any?>, today: LocalDate): List<StreamingNewsItem> {
        val cache = obj(state["defaultClient"]) ?: state
        val root = obj(cache["ROOT_QUERY"]) ?: error("JustWatch: formato de datos desconocido")
        fun resolve(value: Any?): Map<String, Any?>? {
            val o = obj(value) ?: return null
            val ref = o.text("__ref") ?: o.text("id")?.takeIf { o.text("type") == "id" }
            return if (ref != null) obj(cache[ref]) else o
        }
        fun content(node: Map<String, Any?>?) = node?.let { resolve(it.field("content")) }
        val packages = cache.entries.mapNotNull { (k,v) ->
            val p = obj(v)
            if (!k.startsWith("Package:") || p == null) null
            else p.text("shortName")?.let { it to (p.text("clearName") ?: p.text("technicalName") ?: "") }
        }.toMap()
        val buckets = root.filterKeys { it.startsWith("newTitles(") }
        require(buckets.isNotEmpty()) { "JustWatch: no se encontró la línea de tiempo" }
        val results = ArrayList<StreamingNewsItem>()
        var recognised = 0
        for ((key, value) in buckets) {
            if (!Regex("\"country\"\\s*:\\s*\"ES\"").containsMatchIn(key) ||
                !Regex("\"pageType\"\\s*:\\s*\"NEW\"").containsMatchIn(key)) continue
            val day = Regex("\"date\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"").find(key)?.groupValues?.get(1) ?: continue
            val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: continue
            if (date > today || date < today.minusDays(14)) continue
            val code = Regex("\"packages\"\\s*:\\s*\\[\\s*\"([a-z0-9]+)\"\\s*\\]").find(key)?.groupValues?.get(1) ?: continue
            val conn = resolve(value) ?: continue
            val edges = conn["edges"] as? List<*> ?: continue
            recognised++
            for (edgeRef in edges) {
                val edge = resolve(edgeRef) ?: continue
                val node = resolve(edge["node"]) ?: continue
                val kind = node.text("__typename") ?: continue
                if (kind !in setOf("Movie", "Show", "Season", "Episode")) continue
                val c = content(node) ?: continue
                val parent = resolve(node["show"])
                val parentContent = content(parent)
                val offer = resolve(edge.field("newOffer"))
                val offerPackage = resolve(offer?.get("package"))
                val provider = offerPackage?.text("clearName") ?: packages[code]
                if (offerPackage?.text("shortName")?.let { it != code } == true) continue
                val service = platform(code, provider) ?: continue
                val name = provider?.takeIf { it.isNotBlank() } ?: when(service) {
                    "netflix" -> "Netflix"; "prime" -> "Prime Video"; "disney" -> "Disney+"
                    "filmin" -> "Filmin"; "rtve" -> "RTVE Play"; "atres" -> "Atresplayer"; else -> continue
                }
                val monetization = offer?.text("monetizationType")
                if (monetization != null && monetization !in setOf("FLATRATE", "FREE", "ADS")) continue
                val path = safePath(c.text("fullPath")) ?: continue
                val rawTitle = c.text("title") ?: continue
                val title = if (kind == "Season") {
                    val parentTitle = parentContent?.text("title") ?: parentContent?.text("originalTitle")
                    val season = c.number("seasonNumber").takeIf { it > 0 }?.let { "Temporada $it" }
                        ?: rawTitle.takeIf { it.startsWith("Temporada", true) }
                    if (parentTitle != null) listOfNotNull(parentTitle, season).joinToString(" · ")
                    else if (rawTitle.startsWith("Temporada", true) || rawTitle.startsWith("season-", true)) continue
                    else rawTitle
                } else rawTitle
                val id = node.text("id") ?: path
                val poster = art(c.field("posterUrl") as? String) ?: art(parentContent?.field("posterUrl") as? String)
                val count = if(kind == "Season") (offer?.number("newElementCount") ?: 0).coerceIn(0, 1000) else if(kind == "Episode") 1 else 0
                results.add(StreamingNewsItem(id, title, name, service, kind, day, "https://www.justwatch.com$path", poster, count,
                    monetization in setOf("FLATRATE", "FREE", "ADS")))
            }
        }
        require(recognised > 0) { "JustWatch: formato de novedades no reconocido o sin fechas recientes" }
        return order(results)
    }
    fun order(items: List<StreamingNewsItem>): List<StreamingNewsItem> = items.sortedByDescending { it.date }
        .distinctBy { Triple(it.id, it.platform, it.date) }
    fun section(items: List<StreamingNewsItem>, section: String, today: LocalDate): List<StreamingNewsItem> = order(items)
        .filter { runCatching { LocalDate.parse(it.date) in today.minusDays(14)..today }.getOrDefault(false) }
        .filter { when(section) {
            "movies" -> it.kind == "Movie"
            "series" -> it.kind in setOf("Show", "Season")
            "episodes" -> it.kind == "Episode" || it.newEpisodes > 0
            else -> false
        } }.take(30)
}
