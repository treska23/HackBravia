package com.hackbravia.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import java.io.File
import java.io.InputStream
import kotlin.math.max

internal class KeyArt(private val context: Context) {
    data class Cover(val file: String, val title: String, val local: File? = null) {
        val key = local?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}" } ?: file
    }

    private val preferences = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    private var remaining = ArrayDeque<String>()
    private var previous = preferences.getString("heroArtworkFile", null)
    private var catalog = emptyList<Cover>()

    fun refresh(): List<Cover> {
        val bundledNames = context.assets.list(FOLDER).orEmpty().filter(::isImage).sorted()
        val bundledTitles = titles { context.assets.open("$FOLDER/catalog.json") }
        val bundled = bundledNames.filter { it in bundledTitles }.map { Cover(it, bundledTitles.getValue(it)) }
        val external = context.getExternalFilesDir(null)?.resolve(FOLDER)
        // A v2 catalog is authoritative. Never merge legacy hb100 entries (stills,
        // duplicates, or art without classification) back into the curated rotation.
        val externalCovers = if (external == null) emptyList() else {
            val names = titles { external.resolve("catalog.json").inputStream() }
            external.listFiles()?.asSequence()
                ?.filter { it.isFile && it.name in names && isImage(it.name) && it.length() in 1..MAX_FILE_BYTES }
                ?.filter { file -> runCatching { isFullscreen { file.inputStream() } }.getOrDefault(false) }
                ?.sortedBy { it.name }
                ?.take(150)
                ?.map { Cover(it.name, names.getValue(it.name), it) }
                ?.toList().orEmpty()
        }
        val updated = externalCovers.ifEmpty { bundled }
        if (updated != catalog) remaining.clear()
        catalog = updated
        return updated
    }

    fun next(): Cover? {
        if (catalog.isEmpty()) return null
        if (remaining.isEmpty()) {
            val order = catalog.map { it.file }.shuffled()
            val first = order.firstOrNull { it != previous } ?: order.first()
            remaining = ArrayDeque(listOf(first) + order.filterNot { it == first })
        }
        if (remaining.first() == previous && remaining.size > 1) remaining.addLast(remaining.removeFirst())
        val next = remaining.removeFirst()
        return catalog.first { it.file == next }.also(::select)
    }

    fun select(cover: Cover) {
        remaining.remove(cover.file)
        previous = cover.file
        preferences.edit().putString("heroArtworkFile", cover.file).apply()
    }

    fun decode(cover: Cover, longEdge: Int): Bitmap? {
        val decoded = runCatching {
            if (!isFullscreen { stream(cover) }) null else decodeAt({ stream(cover) }, longEdge)
        }.getOrNull()
        if (decoded != null || cover.local == null) return decoded
        return runCatching {
            if (!isFullscreen { context.assets.open("$FOLDER/${cover.file}") }) null
            else decodeAt({ context.assets.open("$FOLDER/${cover.file}") }, longEdge)
        }.getOrNull()
    }

    private fun stream(cover: Cover): InputStream =
        cover.local?.inputStream() ?: context.assets.open("$FOLDER/${cover.file}")

    private fun titles(stream: () -> InputStream): Map<String, String> = runCatching {
        val buffer = ByteArray(64 * 1024 + 1)
        val count = stream().use {
            var total = 0
            while (total < buffer.size) {
                val read = it.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            total
        }
        require(count < buffer.size)
        val entries = JSONArray(String(buffer, 0, count, Charsets.UTF_8))
        buildMap {
            for (index in 0 until entries.length()) {
                val item = entries.optJSONObject(index) ?: continue
                val file = item.optString("file")
                val title = item.optString("title").trim().take(120)
                val kind = item.optString("artworkKind")
                val forbidden = Regex("(?i)fotograma|screencap|screenshot|episode still|captura de episodio")
                if (item.optBoolean("approvedFullscreen", false) &&
                    item.optInt("artworkSchema", 0) == 2 && kind in setOf("promotional_art", "original_illustration", "poster") &&
                    !forbidden.containsMatchIn(title) && isImage(file) && title.isNotEmpty()) put(file, title)
            }
        }
    }.getOrDefault(emptyMap())

    private fun isFullscreen(stream: () -> InputStream): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, bounds) }
        return bounds.outWidth in 960..3840 && bounds.outHeight in 540..2160 &&
            bounds.outWidth * 9 == bounds.outHeight * 16
    }

    private fun name(file: String) = file.substringBeforeLast('.').replace(Regex("[_-]+"), " ")
    private fun isImage(file: String) = file.length <= 150 && '/' !in file && '\\' !in file &&
        file.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp")

    companion object {
        const val FOLDER = "keyart"
        private const val MAX_FILE_BYTES = 16L * 1024 * 1024

        fun decodeAt(stream: () -> InputStream?, longEdge: Int): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream()?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0 ||
                options.outWidth > 12000 || options.outHeight > 12000) return null
            val edge = max(options.outWidth, options.outHeight)
            options.inSampleSize = 1
            while (edge / (options.inSampleSize * 2) >= longEdge) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            val bitmap = stream()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
            val actualEdge = max(bitmap.width, bitmap.height)
            if (actualEdge <= longEdge) return bitmap
            val scaled = Bitmap.createScaledBitmap(bitmap,
                (bitmap.width * longEdge / actualEdge).coerceAtLeast(1),
                (bitmap.height * longEdge / actualEdge).coerceAtLeast(1), true)
            if (bitmap !== scaled) bitmap.recycle()
            return scaled
        }
    }
}
