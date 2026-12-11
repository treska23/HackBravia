package com.hackbravia.home

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.util.UUID
import kotlin.math.max

class PlaybackHistory : NotificationListenerService() {
    private val worker = HandlerThread("HackBraviaHistory")
    private lateinit var handler: Handler
    private val sessions = linkedMapOf<MediaSession.Token, Session>()
    private val inspected = mutableSetOf<String>()
    private var lastSessionSummary: Set<String>? = null
    private val manager by lazy { getSystemService(MediaSessionManager::class.java) }
    private val component by lazy { ComponentName(this, PlaybackHistory::class.java) }
    private val updates = MediaSessionManager.OnActiveSessionsChangedListener { observe(it.orEmpty()) }
    private val poll = object : Runnable {
        override fun run() {
            if (!connected) return
            runCatching { observe(manager.getActiveSessions(component)) }.onFailure {
                Log.w(PlaybackLibrary.TAG,"Media session poll unavailable (${it.javaClass.simpleName})")
            }
            sessions.values.forEach { it.schedule() }
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        worker.start()
        handler = Handler(worker.looper)
    }

    override fun onListenerConnected() {
        setConnected(true)
        handler.post {
            try {
                manager.addOnActiveSessionsChangedListener(updates, component, handler)
                observe(manager.getActiveSessions(component))
                handler.removeCallbacks(poll)
                handler.postDelayed(poll,15_000L)
            } catch (e: RuntimeException) {
                Log.w(PlaybackLibrary.TAG, "Media sessions unavailable (${e.javaClass.simpleName})")
            }
            runCatching { activeNotifications.orEmpty().forEach(::readNotification) }
                .onFailure { Log.w(PlaybackLibrary.TAG, "Media notifications unavailable (${it.javaClass.simpleName})") }
        }
        Log.i(PlaybackLibrary.TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        setConnected(false)
        handler.post(::unregister)
        Log.i(PlaybackLibrary.TAG, "Notification listener disconnected")
    }

    override fun onDestroy() {
        setConnected(false)
        handler.post(::unregister)
        worker.quitSafely()
        super.onDestroy()
    }

    private fun setConnected(value: Boolean) {
        connected = value
        getSharedPreferences(PlaybackLibrary.PREFS, MODE_PRIVATE).edit()
            .putLong(PlaybackLibrary.STATUS, System.currentTimeMillis()).apply()
    }

    private fun unregister() {
        handler.removeCallbacks(poll)
        runCatching { manager.removeOnActiveSessionsChangedListener(updates) }
        observe(emptyList())
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (connected) handler.post { readNotification(notification) }
    }

    private fun observe(controllers: List<MediaController>) {
        val videoOwners = controllers.filter { supportsVideo(this, it.packageName) }.map { it.packageName }.toSet()
        if (videoOwners != lastSessionSummary) {
            Log.i(PlaybackLibrary.TAG, "Video session packages: ${videoOwners.sorted().joinToString().ifEmpty { "none" }}")
            lastSessionSummary = videoOwners
        }
        val tokens = controllers.mapTo(hashSetOf()) { it.sessionToken }
        sessions.keys.filterNot { it in tokens }.forEach { token ->
            val session = sessions.remove(token) ?: return@forEach
            handler.removeCallbacks(session.capture)
            session.controller.unregisterCallback(session)
        }
        for (controller in controllers) {
            if (controller.sessionToken in sessions || !supportsVideo(this, controller.packageName)) continue
            val session = Session(controller)
            controller.registerCallback(session, handler)
            sessions[controller.sessionToken] = session
            session.schedule()
        }
    }

    private inner class Session(val controller: MediaController) : MediaController.Callback() {
        private var previous: PlaybackItem? = null
        private var previousState: Int? = null
        private var changedAt = 0L
        val capture = Runnable {
            try {
                val state = controller.playbackState ?: return@Runnable
                if (state.state != PlaybackState.STATE_PLAYING && state.state != PlaybackState.STATE_PAUSED) return@Runnable
                val metadata = controller.metadata
                val item = fromMetadata(this@PlaybackHistory, controller, metadata)
                if (item == null) {
                    if (inspected.add(controller.packageName)) {
                        Log.i(PlaybackLibrary.TAG, "${controller.packageName}: active session without a usable video title (keys=${metadata?.size() ?: 0})")
                    }
                    previous = null
                    return@Runnable
                }
                if (previous != null && previous?.matches(item) != true) changedAt = SystemClock.elapsedRealtime()
                val position = state.position.takeIf {
                    it >= 0 && (changedAt == 0L || state.lastPositionUpdateTime >= changedAt - 1_500) &&
                        (item.duration <= 0 || it <= item.duration)
                } ?: -1
                val published = item.image
                val picture = published?.takeIf { it.scheme == "https" }
                    ?: savePoster(item, metadata?.description?.iconBitmap ?: currentQueueDescription(controller)?.iconBitmap)
                    ?: published
                val sameItem = previous?.matches(item) == true
                val resumed = (sameItem && previousState != state.state) ||
                    (!sameItem && state.state == PlaybackState.STATE_PLAYING)
                PlaybackLibrary.record(this@PlaybackHistory, item.copy(
                    position = position, image = picture, lastPlayed = System.currentTimeMillis()
                ), force = resumed)
                previous = item
                previousState = state.state
            } catch (e: RuntimeException) {
                Log.w(PlaybackLibrary.TAG, "Unable to read session from ${controller.packageName} (${e.javaClass.simpleName})")
            }
        }

        fun schedule() {
            handler.removeCallbacks(capture)
            handler.postDelayed(capture, 350)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) = schedule()
        override fun onPlaybackStateChanged(state: PlaybackState?) = schedule()
        override fun onExtrasChanged(extras: Bundle?) = schedule()
        override fun onSessionDestroyed() {
            handler.removeCallbacks(capture)
            controller.unregisterCallback(this)
            sessions.remove(controller.sessionToken)
        }
    }

    private fun readNotification(posted: StatusBarNotification) {
        val owner = posted.packageName
        if (!connected || !supportsVideo(this, owner)) return
        try {
            val notification = posted.notification
            val extras = notification.extras ?: return
            val template = extras.getString(Notification.EXTRA_TEMPLATE)
            if (template != "android.app.Notification\$MediaStyle" &&
                template != "android.app.Notification\$DecoratedMediaCustomViewStyle") return
            val token = extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
            val controller = token?.let { MediaController(this, it) }?.takeIf { it.packageName == owner }
            val state = controller?.playbackState
            if (state != null && state.state !in setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED)) return
            if (state == null && !posted.isOngoing) return
            if (controller != null && fromMetadata(this, controller, controller.metadata) != null) return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()?.take(300)
                ?.takeIf { isTitle(this, owner, it) } ?: return
            val metadata = controller?.metadata
            // Only reuse a position when the publishing app explicitly links this
            // notification to a session and both updates describe the same interval.
            val notificationElapsed = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - posted.postTime)
            val correlated = state?.takeIf {
                it.lastPositionUpdateTime > 0 &&
                    kotlin.math.abs(it.lastPositionUpdateTime - notificationElapsed) <= 3_000
            }
            val item = PlaybackItem(owner, title, mediaId = metadata?.description?.mediaId,
                position = correlated?.position?.takeIf { it >= 0 } ?: -1,
                duration = if (correlated != null) metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)
                    ?.takeIf { it > 0 } ?: -1 else -1,
                source = "notification", lastPlayed = posted.postTime)
            val bitmap = extras.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
                ?: (notification.getLargeIcon()?.loadDrawable(this) as? android.graphics.drawable.BitmapDrawable)?.bitmap
            PlaybackLibrary.record(this, item.copy(image = savePoster(item, bitmap)))
        } catch (e: RuntimeException) {
            Log.i(PlaybackLibrary.TAG, "Media notification unavailable for $owner (${e.javaClass.simpleName})")
        }
    }

    private fun savePoster(item: PlaybackItem, bitmap: Bitmap?): Uri? {
        bitmap ?: return null
        return runCatching {
            val directory = File(filesDir, "playback-art").apply { mkdirs() }
            val key = UUID.nameUUIDFromBytes(item.focusKey.toByteArray(Charsets.UTF_8))
            val path = File(directory, "$key.jpg")
            if (!path.isFile) {
                val edge = max(bitmap.width, bitmap.height)
                val scaled = if (edge > 960) Bitmap.createScaledBitmap(bitmap,
                    (bitmap.width * 960 / edge).coerceAtLeast(1), (bitmap.height * 960 / edge).coerceAtLeast(1), true)
                    else bitmap
                val file = AtomicFile(path)
                val output = file.startWrite()
                try {
                    check(scaled.compress(Bitmap.CompressFormat.JPEG, 86, output))
                    file.finishWrite(output)
                } catch (e: Exception) {
                    file.failWrite(output)
                    throw e
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
                directory.listFiles { candidate -> candidate.extension == "jpg" }
                    ?.sortedByDescending { it.lastModified() }?.drop(64)?.forEach { it.delete() }
            }
            Uri.fromFile(path)
        }.getOrNull()
    }

    companion object {
        @Volatile internal var connected = false
            private set

        private val videoApps = setOf(
            "com.netflix.ninja", "com.movistarplus.androidtv", "com.amazon.amazonvideo.livingroom",
            "es.local.netflix.tv", "com.google.android.youtube.tv", "com.disney.disneyplus",
            "com.crunchyroll.crunchyroid", "com.apple.atve.androidtv.appletv", "com.wbd.stream",
            "com.hbo.hbonow", "com.hbo.hbomax", "com.plexapp.android", "org.xbmc.kodi",
            "org.jellyfin.androidtv", "com.dazn", "com.skyshowtime.skyshowtime.google"
        )
        private val audioApps = setOf("com.spotify.tv.android", "com.spotify.music", "com.google.android.youtube.tvmusic")

        private fun supportsVideo(context: Context, owner: String): Boolean =
            owner != context.packageName && owner !in audioApps &&
                (owner in videoApps || context.packageManager.getLeanbackLaunchIntentForPackage(owner) != null)

        private fun isTitle(context: Context, owner: String, title: String): Boolean {
            if (title.isBlank() || title.equals(owner, true)) return false
            val app = runCatching {
                val packages = context.packageManager
                packages.getApplicationLabel(packages.getApplicationInfo(owner, 0)).toString().trim()
            }.getOrNull()
            return !title.equals(app, true)
        }

        private fun fromMetadata(context: Context, controller: MediaController, meta: MediaMetadata?): PlaybackItem? {
            val owner = controller.packageName
            if (owner !in videoApps &&
                (meta?.getString(MediaMetadata.METADATA_KEY_ALBUM) != null ||
                    meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) != null)) return null
            val extras = controller.extras
            val playbackExtras = controller.playbackState?.extras
            val queue = currentQueueDescription(controller)
            fun field(vararg names: String, numeric: Boolean = false): String? {
                for (name in names) {
                    for (candidate in listOf(meta?.getString(name), extras?.get(name), playbackExtras?.get(name), queue?.extras?.get(name))) {
                        val value = when (candidate) {
                            is CharSequence -> candidate.toString()
                            is Number -> candidate.takeIf { numeric }?.toString()
                            else -> null
                        }
                        if (!value.isNullOrBlank()) return value.trim().take(300)
                    }
                    if (numeric && meta?.containsKey(name) == true) {
                        val number = meta.getLong(name)
                        if (number > 0) return number.toString()
                    }
                }
                return null
            }
            val title = listOfNotNull(meta?.getString(MediaMetadata.METADATA_KEY_TITLE),
                meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE), meta?.description?.title?.toString(),
                field(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                field("mediaTitle", "videoTitle"), queue?.title?.toString())
                .map { it.trim().take(300) }.firstOrNull { isTitle(context, owner, it) } ?: return null
            val episode = field("android.media.metadata.EPISODE_TITLE", "episodeTitle", "episode_title")
            val series = field("android.media.metadata.SERIES_TITLE", "seriesTitle", "series_title")
            val season = field("android.media.metadata.SEASON_NUMBER", "seasonNumber", "season_number", numeric = true)
            val number = field("android.media.metadata.EPISODE_NUMBER", "episodeNumber", "episode_number", numeric = true)
            val mediaType = field("android.media.metadata.MEDIA_TYPE", "mediaType", "media_type")?.lowercase()
            val image = sequenceOf(
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI
            ).mapNotNull { field(it)?.let(Uri::parse) }.firstOrNull(PlaybackLibrary::publicArt)
                ?: queue?.iconUri?.takeIf(PlaybackLibrary::publicArt)
            val publishedUri = (meta?.description?.mediaUri ?: queue?.mediaUri)
                ?.takeIf { it.scheme in setOf("https", "http") }
                ?.toString()
            return PlaybackItem(owner, title, mediaId = (meta?.description?.mediaId ?: queue?.mediaId)?.take(400),
                kind = when {
                    mediaType in setOf("movie", "series", "season", "episode") -> mediaType
                    episode != null || number != null -> "episode"
                    else -> null
                },
                series = series, episode = episode, seasonNumber = season, episodeNumber = number,
                image = image, link = publishedUri, duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1)
        }

        private fun currentQueueDescription(controller: MediaController): android.media.MediaDescription? {
            val playingId = controller.playbackState?.activeQueueItemId ?: return null
            if (playingId == MediaSession.QueueItem.UNKNOWN_ID.toLong()) return null
            return controller.queue?.firstOrNull { it.queueId == playingId }?.description
        }

        internal fun sessionFor(context: Context, item: PlaybackItem): MediaController? {
            if (!connected || !PlaybackLibrary.enabled(context)) return null
            return runCatching {
                val manager = context.getSystemService(MediaSessionManager::class.java)
                val component = ComponentName(context, PlaybackHistory::class.java)
                manager.getActiveSessions(component).firstOrNull { controller ->
                    if (controller.packageName != item.owner) return@firstOrNull false
                    val state = controller.playbackState ?: return@firstOrNull false
                    state.state == PlaybackState.STATE_PAUSED &&
                        (state.actions and PlaybackState.ACTION_PLAY) != 0L &&
                        fromMetadata(context, controller, controller.metadata)?.matches(item) == true
                }
            }.getOrNull()
        }
    }
}
