package com.hackbravia.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.provider.Settings
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackItem(
    val owner: String,
    val title: String,
    val mediaId: String? = null,
    val kind: String? = null,
    val series: String? = null,
    val episode: String? = null,
    val seasonNumber: String? = null,
    val episodeNumber: String? = null,
    val image: Uri? = null,
    val link: String? = null,
    val position: Long = -1,
    val duration: Long = -1,
    val lastPlayed: Long = 0,
    val source: String = "session",
    val percent: Double? = null
) {
    val label: String
        get() = series ?: title
    val episodeLabel: String?
        get() = listOfNotNull(
            listOfNotNull(seasonNumber?.let { "T$it" }, episodeNumber?.let { "E$it" })
                .joinToString(" · ").takeIf { it.isNotBlank() },
            (episode ?: title.takeIf { series != null && it != series })?.takeIf { it != label }
        ).joinToString(" · ").takeIf { it.isNotBlank() }
    val focusKey: String
        get() = listOf(owner, mediaId ?: title, series, episode, seasonNumber, episodeNumber).joinToString("|")

    fun matches(other: PlaybackItem): Boolean {
        if (owner != other.owner) return false
        if (title != other.title && label != other.label &&
            (mediaId == null || mediaId != other.mediaId || source != other.source)) return false
        val hasEpisode = episode != null || episodeNumber != null || seasonNumber != null
        val otherHasEpisode = other.episode != null || other.episodeNumber != null || other.seasonNumber != null
        if (hasEpisode || otherHasEpisode) {
            val sameNumber = episodeNumber != null && episodeNumber == other.episodeNumber &&
                seasonNumber != null && seasonNumber == other.seasonNumber
            val sameEpisode = episode != null && episode == other.episode
            if (!sameNumber && !sameEpisode && (mediaId == null || mediaId != other.mediaId)) return false
            if (seasonNumber != null && other.seasonNumber != null && seasonNumber != other.seasonNumber) return false
            if (episodeNumber != null && other.episodeNumber != null && episodeNumber != other.episodeNumber) return false
            if (episode != null && other.episode != null && episode != other.episode) return false
        }
        // IDs from Watch Next and MediaSession can belong to distinct namespaces.
        return source == "watchNext" || other.source == "watchNext" ||
            mediaId == other.mediaId || mediaId == null || other.mediaId == null
    }

    fun target(context: Context): Intent? {
        val raw = link ?: return null
        val published = runCatching { Intent.parseUri(raw, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return null
        if (published.component?.packageName?.let { it != owner } == true ||
            published.getPackage()?.let { it != owner } == true) return null
        val data = published.data
        if (data?.scheme in setOf("file", "content", "javascript", "intent")) return null
        if (data?.scheme.isNullOrBlank() && published.component == null) return null
        val safe = Intent(if (data != null) Intent.ACTION_VIEW else published.action ?: Intent.ACTION_VIEW)
            .setPackage(owner)
            .setDataAndType(data, published.type)
        published.component?.let { safe.component = it }
        // Preserve scalar episode identifiers without forwarding URI grants or embedded intents.
        if (source == "watchNext") {
            val extras = published.extras
            extras?.keySet()?.forEach { key ->
                when (val value = extras.get(key)) {
                    is String -> safe.putExtra(key, value)
                    is Int -> safe.putExtra(key, value)
                    is Long -> safe.putExtra(key, value)
                    is Boolean -> safe.putExtra(key, value)
                    is Float -> safe.putExtra(key, value)
                    is Double -> safe.putExtra(key, value)
                }
            }
        }
        val activity = safe.resolveActivityInfo(context.packageManager, 0) ?: return null
        return safe.takeIf { activity.packageName == owner && activity.exported }
    }

    private fun toJson(): JSONObject = JSONObject()
        .put("owner", owner).put("title", title).put("mediaId", mediaId).put("kind", kind)
        .put("series", series).put("episode", episode).put("seasonNumber", seasonNumber)
        .put("episodeNumber", episodeNumber).put("image", image?.toString()).put("link", link)
        .put("position", position).put("duration", duration).put("lastPlayed", lastPlayed).put("source", source).put("percent", percent)

    companion object {
        internal fun encode(items: List<PlaybackItem>) = JSONArray(items.map { it.toJson() }).toString()

        internal fun decode(raw: String?): List<PlaybackItem> {
            val array = runCatching { JSONArray(raw ?: "[]") }.getOrDefault(JSONArray())
            return (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                fun text(key: String) = if (item.isNull(key)) null else item.optString(key).trim().takeIf { it.isNotBlank() }
                val owner = text("owner") ?: return@mapNotNull null
                val title = text("title") ?: return@mapNotNull null
                PlaybackItem(owner, title, text("mediaId"), text("kind"), text("series"),
                    text("episode"), text("seasonNumber"), text("episodeNumber"),
                    text("image")?.let(Uri::parse), text("link"),
                    item.optLong("position", -1), item.optLong("duration", -1), item.optLong("lastPlayed"),
                    text("source") ?: "session", item.optDouble("percent", -1.0).takeIf { it in 0.0..100.0 })
            }
        }
    }
}

internal object PlaybackLibrary {
    const val TAG = "HackBraviaPlayback"
    const val PREFS = "history"
    const val ITEMS = "items"
    const val STATUS = "status"

    fun enabled(context: Context): Boolean {
        val component = ComponentName(context, PlaybackHistory::class.java)
        return Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
    }

    fun status(context: Context): String {
        if (!enabled(context)) return "Detección sin autorizar · no se pueden leer sesiones multimedia"
        return if (PlaybackHistory.connected) "Detección activa · ninguna plataforma ha publicado un título utilizable todavía"
        else "Acceso concedido · servicio sin conexión"
    }

    // The service is the single writer for this snapshot.
    fun record(context: Context, current: PlaybackItem, force: Boolean = false) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = PlaybackItem.decode(prefs.getString(ITEMS, null))
        val prior = old.firstOrNull { it.matches(current) }
        if (prior != null && current.source == "notification" && current.lastPlayed < prior.lastPlayed) {
            if (prior.image == null && current.image != null) {
                val enriched = old.map { if (it === prior) it.copy(image = current.image) else it }
                prefs.edit().putString(ITEMS, PlaybackItem.encode(enriched)).apply()
            }
            return
        }
        val entry = current.copy(
            mediaId = current.mediaId ?: prior?.mediaId,
            kind = current.kind ?: prior?.kind,
            series = current.series ?: prior?.series,
            episode = current.episode ?: prior?.episode,
            seasonNumber = current.seasonNumber ?: prior?.seasonNumber,
            episodeNumber = current.episodeNumber ?: prior?.episodeNumber,
            image = current.image ?: prior?.image,
            link = current.link ?: prior?.link,
            position = current.position.takeIf { it >= 0 } ?: prior?.position ?: -1,
            duration = current.duration.takeIf { it > 0 } ?: prior?.duration ?: -1,
            source = if (current.source == "notification" && prior?.source == "session") "session" else current.source
        )
        if (prior != null) {
            val unchanged = entry.copy(lastPlayed = prior.lastPlayed) == prior
            val onlyPosition = entry.copy(lastPlayed = prior.lastPlayed, position = prior.position) == prior
            if ((unchanged && !force) || (onlyPosition && !force && current.lastPlayed - prior.lastPlayed < 12_000)) return
        }
        val next = (listOf(entry) + old.filterNot { it.matches(entry) }).take(40)
        prefs.edit().putString(ITEMS, PlaybackItem.encode(next)).apply()
        if (prior == null) Log.i(TAG, "Registered playback from ${entry.owner} (${entry.source})")
    }

    fun recent(context: Context): List<PlaybackItem> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val observed = PlaybackItem.decode(prefs.getString(ITEMS, null))
        val merged = watchNext(context).toMutableList()
        for (observedItem in observed) {
            val index = merged.indexOfFirst { it.matches(observedItem) }
            if (index < 0) {
                merged.add(observedItem)
            } else {
                val published = merged[index]
                val latest = listOf(published, observedItem).maxBy { it.lastPlayed }
                merged[index] = published.copy(
                    position = latest.position.takeIf { it >= 0 } ?: published.position,
                    duration = latest.duration.takeIf { it > 0 } ?: published.duration,
                    lastPlayed = latest.lastPlayed,
                    image = published.image ?: observedItem.image,
                    mediaId = observedItem.mediaId ?: published.mediaId,
                    episode = published.episode ?: observedItem.episode,
                    series = published.series ?: observedItem.series,
                    seasonNumber = published.seasonNumber ?: observedItem.seasonNumber,
                    episodeNumber = published.episodeNumber ?: observedItem.episodeNumber
                )
            }
        }
        return merged.sortedByDescending { it.lastPlayed }
    }

    private fun watchNext(context: Context): List<PlaybackItem> = try {
        context.contentResolver.query(
            TvContract.WatchNextPrograms.CONTENT_URI, null, null, null, "last_engagement_time_utc_millis DESC"
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext() && size < 60) {
                    if (cursor.number("watch_next_type") != TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE.toLong()) continue
                    val title = cursor.text("title") ?: continue
                    val owner = cursor.text("package_name") ?: continue
                    val kind = when (cursor.number("type")) {
                        0L -> "movie"
                        1L -> "series"
                        2L -> "season"
                        3L -> "episode"
                        else -> null
                    }
                    val image = cursor.text("poster_art_uri") ?: cursor.text("thumbnail_uri")
                    add(PlaybackItem(owner, title,
                        kind = kind, episode = cursor.text("episode_title"),
                        seasonNumber = cursor.text("season_display_number"), episodeNumber = cursor.text("episode_display_number"),
                        image = image?.let(Uri::parse)?.takeIf(::publicArt),
                        link = cursor.text("intent_uri"), position = cursor.number("last_playback_position_millis"),
                        duration = cursor.number("duration_millis"), lastPlayed = cursor.number("last_engagement_time_utc_millis"),
                        source = "watchNext"))
                }
            }
        }.orEmpty()
    } catch (e: RuntimeException) {
        Log.i(TAG, "Watch Next unavailable (${e.javaClass.simpleName})")
        emptyList()
    }

    fun publicArt(uri: Uri): Boolean =
        uri.scheme in setOf("https", "content", "android.resource")

    private fun Cursor.text(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)?.trim()?.takeIf { it.isNotBlank() }

    private fun Cursor.number(column: String): Long =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong) ?: -1
}
