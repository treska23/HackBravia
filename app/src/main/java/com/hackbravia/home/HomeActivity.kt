package com.hackbravia.home

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.database.ContentObserver
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.net.Uri
import android.media.tv.TvContract
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlin.math.*

private fun color(s: String) = Color.parseColor(s)

class HomeActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private val rows = mutableListOf<MutableList<View>>()
        private val navigation = mutableListOf<View>()
    private val sectionTargets = mutableMapOf<String, MutableList<View>>()
    private var lastContent: View? = null
    private val positions = mutableMapOf<Int,Int>()
    private val white = "#F4F6F8"
    private val muted = "#C0C8D4"
    private val focusColor = "#E7F0F5"
        private val displayFont by lazy {Typeface.create("sans-serif-medium",Typeface.NORMAL)}
    private val bodyFont by lazy {Typeface.create("sans-serif",Typeface.NORMAL)}
    private val monoFont by lazy {Typeface.MONOSPACE}
    private fun d(n:Int) = (n*resources.displayMetrics.density+.5f).toInt()
    private fun box(vertical:Boolean=false) = LinearLayout(this).apply {
        orientation = if(vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        clipChildren=false
        clipToPadding=false
    }
    private fun label(value:String,size:Int,tint:String=white,font:String="sans-serif") = TextView(this).apply {
        text=value
        textSize=size.toFloat()
        setTextColor(color(tint))
        typeface=when(font) { "sans-serif-condensed" -> displayFont; "monospace" -> monoFont; else -> bodyFont }
        includeFontPadding=false
    }
    private fun shape(fill:String,edge:String,radius:Int=1) = GradientDrawable().apply {
        setColor(color(fill))
        setStroke(d(1),color(edge))
        cornerRadius=d(radius).toFloat()
    }
    // Resolve focus from the live rows on every key press. No captured indices from
    // a previous render and no automatic framework fall-through on DPAD events.
    private fun live(v: View?) = v != null && v.isAttachedToWindow && v.isShown && v.isFocusable && v.isEnabled
    private fun restoreBanner(v: View) {
        if (!::scroll.isInitialized || rows.firstOrNull()?.contains(v) != true) return
        // The hero button sits at the bottom of the banner. Showing only its
        // rectangle leaves the banner scrolled off screen; reveal the whole top.
        scroll.post {
            if (!isDestroyed && !isFinishing && live(v) && v.isFocused) scroll.scrollTo(0, 0)
        }
    }
    private fun focusContent(v: View?): Boolean {
        if (v == null || !live(v) || !v.requestFocus()) return false
        restoreBanner(v)
        return true
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key !in setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) return super.dispatchKeyEvent(event)
        // Both press and release belong to navigation, never to click/launch.
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val current = currentFocus
        val nav = navigation.indexOf(current)
        if (nav >= 0) {
            when (key) {
                KeyEvent.KEYCODE_DPAD_UP -> focusContent(navigation.getOrNull(nav - 1))
                KeyEvent.KEYCODE_DPAD_DOWN -> focusContent(navigation.getOrNull(nav + 1))
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!focusContent(lastContent)) focusContent(rows.firstOrNull()?.firstOrNull())
            }
            return true
        }
        val available = rows.map { row -> row.filter { live(it) } }
        val r = available.indexOfFirst { current in it }
        if (r < 0) {
            if (!focusContent(lastContent)) focusContent(available.firstOrNull { it.isNotEmpty() }?.firstOrNull())
            return true
        }
        val c = available[r].indexOf(current)
        val direction = when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> HomeNavigation.Direction.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> HomeNavigation.Direction.RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> HomeNavigation.Direction.UP
            else -> HomeNavigation.Direction.DOWN
        }
        if (direction == HomeNavigation.Direction.LEFT && c == 0) {
            // Return to the side menu only at the left edge, never launch anything.
            focusContent(navigation.firstOrNull())
        } else {
            val target = HomeNavigation.move(available.map { it.size }, r, c, direction)
            if (target != null) focusContent(available[target.row][target.column])
            else if (direction == HomeNavigation.Direction.UP && r == 0 && current != null) restoreBanner(current)
        }
        return true
    }
    override fun onBackPressed() {
        // HOME is not a normal activity to dismiss. Keep a safe focus at the top.
        focusContent(rows.firstOrNull()?.firstOrNull())
        if (::scroll.isInitialized) scroll.scrollTo(0, 0)
    }
    private fun panel(v:View,row:MutableList<View>,action:()->Unit) {
        row.add(v)
        v.isFocusable=true
        v.isClickable=true
        v.setOnClickListener { action() }
        val selection=shape("#00FFFFFF",focusColor,12).apply {setStroke(d(2),color(focusColor))}
        v.setOnFocusChangeListener { _,f ->
            v.foreground=if(f) selection else null
            v.animate().scaleX(if(f) 1.035f else 1f).scaleY(if(f) 1.035f else 1f).setDuration(125).start()
            if(f){
                val r = rows.indexOfFirst { it === row }
                val index = row.indexOf(v)
                if (r >= 0 && index >= 0) {
                    positions[r]=index; lastContent=v
                }
                v.post {
                    // A refresh may have removed this card before the posted callback.
                    // Let Android's scroll containers reveal the current descendant safely.
                    if (!isDestroyed && !isFinishing && live(v) && v.isFocused && rows.any { v in it }) {
                        if (rows.firstOrNull() === row) scroll.scrollTo(0, 0)
                        else {
                            val bounds=Rect(0,0,v.width,v.height)
                            v.requestRectangleOnScreen(bounds, false)
                        }
                    }
                }
            }
        }
    }
    private fun newRow() = mutableListOf<View>().also { rows.add(it) }
    private fun info(title:String,msg:String) { AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("Volver",null).show() }
    private fun chooseInput() {
        val native = Intent().setClassName("com.sony.dtv.tvx","com.sony.dtv.tvx.inputselect.InputSelectionActivity")
        try {
            startActivity(native)
            return
        } catch (_: SecurityException) {
            // Some firmware restricts the Sony selector to system applications.
        } catch (_: android.content.ActivityNotFoundException) {
            // Use the platform TV input list when the vendor selector is absent.
        }
        val manager=getSystemService(android.media.tv.TvInputManager::class.java)
        val ports=manager.tvInputList.filter { it.type==android.media.tv.TvInputInfo.TYPE_HDMI && it.isPassthroughInput }
            .sortedBy { it.loadLabel(this).toString() }
        if(ports.isEmpty()){info("Entradas HDMI","Android TV no ha publicado entradas HDMI.");return}
        val names=ports.map { it.loadCustomLabel(this) ?: it.loadLabel(this) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Entradas HDMI").setItems(names){_,i->
            val uri=android.media.tv.TvContract.buildChannelUriForPassthroughInput(ports[i].id)
            try { open(Intent(Intent.ACTION_VIEW,uri)) } catch (_:SecurityException){info("Entradas HDMI","El sistema ha restringido la apertura de esta entrada.")}
        }.show()
    }

    private fun open(intent:Intent) {
        try {startActivity(intent)} catch (_:android.content.ActivityNotFoundException){info("Acceso no disponible","La televisión no ofrece una actividad compatible.")} catch (_:SecurityException){info("Acceso restringido","La plataforma no permite abrir este acceso.")}
    }
    private val pictures = java.util.concurrent.Executors.newFixedThreadPool(2)
    private val backgrounds = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val bridgeReader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var refreshDFlix: (() -> Unit)? = null
    private var refreshFeeds: (() -> Unit)? = null
    private val feedReader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val newsReader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val bridgeActions = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val historyReader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var refreshHistory: (() -> Unit)? = null
    private var refreshArt: ((Boolean) -> Unit)? = null
    private val pendingHistory = Runnable { refreshHistory?.invoke() }
    private val pollHistory = object : Runnable { override fun run() { scheduleHistory(); refreshDFlix?.invoke(); refreshFeeds?.invoke(); main.postDelayed(this, 60_000L) } }
    private val artIntervalMs = 300_000L // 5 minutos
    private val rotateArt = object : Runnable {
        override fun run() {
            if (hasWindowFocus()) refreshArt?.invoke(true)
            main.postDelayed(this, artIntervalMs)
        }
    }
    private fun scheduleHistory() {
        main.removeCallbacks(pendingHistory)
        main.postDelayed(pendingHistory, 300)
    }
    private val historyChanges = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> scheduleHistory() }
    private val watchNextChanges = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = scheduleHistory()
    }

    override fun onStart() {
        super.onStart()
        getSharedPreferences(PlaybackLibrary.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(historyChanges)
        runCatching { contentResolver.registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, watchNextChanges) }
    }

    override fun onResume() {
        super.onResume()
        refreshArt?.invoke(false)
        scheduleHistory()
        refreshDFlix?.invoke()
        refreshFeeds?.invoke()
        main.removeCallbacks(rotateArt)
        main.postDelayed(rotateArt, artIntervalMs)
        main.removeCallbacks(pollHistory)
        main.postDelayed(pollHistory,60_000L)
    }

    override fun onPause() {
        main.removeCallbacks(pollHistory)
        main.removeCallbacks(rotateArt)
        super.onPause()
    }

    override fun onStop() {
        main.removeCallbacks(pendingHistory)
        getSharedPreferences(PlaybackLibrary.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(historyChanges)
        runCatching { contentResolver.unregisterContentObserver(watchNextChanges) }
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        pictures.shutdownNow()
        backgrounds.shutdownNow()
        historyReader.shutdownNow()
        bridgeActions.shutdownNow()
        bridgeReader.shutdownNow()
        feedReader.shutdownNow()
        newsReader.shutdownNow()
        super.onDestroy()
    }

    private fun accountSettings(kind:String) {
        val name=if(kind=="youtube") "YouTube" else "Spotify"
        AlertDialog.Builder(this).setTitle("Vincular $name")
            .setMessage("Desde el PC ejecuta VINCULAR-CUENTAS.cmd de esta versión. Selecciona $name, autoriza la misma cuenta en el navegador y sincroniza. No se piden contraseñas en HackBravia. La pantalla se actualiza al volver al inicio.")
            .setPositiveButton("Recargar fila"){_,_->refreshFeeds?.invoke()}.setNegativeButton("Volver",null).show()
    }
    private fun playbackSettings() {
        if (PlaybackLibrary.enabled(this)) {
            info("Detección de reproducción", PlaybackLibrary.status(this))
            return
        }
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            info("Acceso a notificaciones", "Este televisor no ofrece el ajuste de acceso a notificaciones. Puedes concederlo desde un ordenador con ADB y tu autorización.")
        } catch (_: SecurityException) {
            info("Acceso a notificaciones", "Android ha restringido la apertura de este ajuste.")
        }
    }

    private val posterCache = object : android.util.LruCache<String, Bitmap>(7 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun loadPoster(uri: Uri, longEdge: Int): Bitmap? {
        val key = "${uri}:$longEdge"
        posterCache.get(key)?.let { return it }
        val image = if (uri.scheme == "https") {
            val directory = cacheDir.resolve("remote-posters")
            val id = java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray(Charsets.UTF_8))
            val file = directory.resolve("$id.img")
            val cached = if (file.isFile) KeyArt.decodeAt({ file.inputStream() }, longEdge) else null
            cached ?: downloadPoster(uri, file, longEdge)
        } else if (uri.scheme == "file") {
            val path = java.io.File(uri.path ?: return null).canonicalFile
            if (path.parentFile != filesDir.resolve("playback-art").canonicalFile &&
                (path.parentFile != cacheDir.canonicalFile || !path.name.startsWith("poster-"))) return null
            KeyArt.decodeAt({ path.inputStream() }, longEdge)
        } else if (uri.scheme in setOf("content", "android.resource")) {
            KeyArt.decodeAt({ contentResolver.openInputStream(uri) }, longEdge)
        } else null
        return image?.also { posterCache.put(key, it) }
    }

    private fun downloadPoster(uri: Uri, file: java.io.File, longEdge: Int): Bitmap? {
        val connection = java.net.URL(uri.toString()).openConnection() as javax.net.ssl.HttpsURLConnection
        val bytes = try {
            connection.connectTimeout = 3500
            connection.readTimeout = 3500
            connection.inputStream.use { it.readBytesLimited() }
        } finally { connection.disconnect() } ?: return null
        val decoded = KeyArt.decodeAt({ bytes.inputStream() }, longEdge) ?: return null
        synchronized(posterCache) {
            runCatching {
                val directory = file.parentFile ?: return@runCatching
                directory.mkdirs()
                val atomic = android.util.AtomicFile(file)
                val output = atomic.startWrite()
                try {
                    output.write(bytes)
                    atomic.finishWrite(output)
                } catch (e: java.io.IOException) {
                    atomic.failWrite(output)
                    throw e
                }
                var retained = 0L
                directory.listFiles { path -> path.extension == "img" }
                    ?.sortedByDescending { it.lastModified() }?.forEach { path ->
                        retained += path.length()
                        if (retained > 36L * 1024 * 1024) path.delete()
                    }
            }
        }
        return decoded
    }

    private fun java.io.InputStream.readBytesLimited():ByteArray? {
        val buffer=ByteArray(8192)
        val out=java.io.ByteArrayOutputStream()
        while(true){
            val n=read(buffer)
            if(n<0) return out.toByteArray()
            if(n+out.size()>8*1024*1024) return null
            out.write(buffer,0,n)
        }
    }

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val stage=FrameLayout(this)
        stage.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(color("#25354C"), color("#18212E"), color("#342C42")))
        val edgeArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        stage.addView(edgeArt, FrameLayout.LayoutParams(-1, -1))
        val heroArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        stage.addView(heroArt, FrameLayout.LayoutParams(-1, -1))
        // Both gradients are translucent: the artwork extends behind every section.
        stage.addView(View(this).apply {background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(color("#30091019"),Color.TRANSPARENT,color("#15091019"),color("#50091019"),color("#A0091019")))},FrameLayout.LayoutParams(-1,-1))
        val root=box()
        stage.addView(root,FrameLayout.LayoutParams(-1,-1))
        val sidebar=box(true).apply {
            setBackgroundColor(color("#300B1119"));gravity=Gravity.CENTER_VERTICAL;setPadding(d(5),d(12),d(5),d(12))
        }
        root.addView(sidebar,LinearLayout.LayoutParams(d(64),-1))
        
        scroll=ScrollView(this).apply {isVerticalScrollBarEnabled=false;isFillViewport=true;clipToPadding=false}
        body=box(true).apply {setPadding(d(24),d(12),d(24),d(30))}
        scroll.addView(body);root.addView(scroll,LinearLayout.LayoutParams(0,-1,1f));setContentView(stage)
        val apps=packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),0)
            .filter {it.activityInfo.packageName!=packageName}.distinctBy {it.activityInfo.packageName}.sortedBy {it.loadLabel(packageManager).toString().lowercase()}
        fun appName(app:android.content.pm.ResolveInfo):String = if(app.activityInfo.packageName=="es.local.netflix.tv") "DFlix" else app.loadLabel(packageManager).toString()
        fun appFor(name:String)=apps.firstOrNull {appName(it).contains(name,true) || (name=="DFlix" && appName(it).replace(" ","").contains("DFlix",true))}
        fun launchApp(app:android.content.pm.ResolveInfo?){
            val intent=app?.let {packageManager.getLeanbackLaunchIntentForPackage(it.activityInfo.packageName)}
            if(intent!=null) open(intent) else info("Aplicación no disponible","No se ha encontrado una aplicación compatible instalada.")
        }
        fun settings(){AlertDialog.Builder(this).setTitle("Ajustes").setItems(arrayOf("Detección de reproducción","Ajustes de la TV","Aplicaciones visibles","Compartir catálogo DFlix","Vincular YouTube","Vincular Spotify")){_,i->
            when(i){0->playbackSettings();1->open(Intent(Settings.ACTION_SETTINGS));2->{
                val prefs=getSharedPreferences("home",MODE_PRIVATE)
                val selected=prefs.getStringSet("appShortcuts",apps.map{it.activityInfo.packageName}.toSet()).orEmpty()
                val checks=apps.map{it.activityInfo.packageName in selected}.toBooleanArray()
                AlertDialog.Builder(this).setTitle("Aplicaciones visibles").setMultiChoiceItems(apps.map(::appName).toTypedArray(),checks){_,j,on->checks[j]=on}
                    .setPositiveButton("Guardar"){_,_->prefs.edit().putStringSet("appShortcuts",apps.filterIndexed{j,_->checks[j]}.map{it.activityInfo.packageName}.toSet()).apply();recreate()}.setNegativeButton("Cancelar",null).show()
            };3->{if(!DFlixBridge.settings(this))info("DFlix","El DFlix instalado no contiene el puente de catálogo. Usa COMPROBAR-DFLIX.cmd en el PC para localizar la misma versión antes de actualizarlo.")};4->accountSettings("youtube");5->accountSettings("spotify")}
        }.show()}
        val keyArt = KeyArt(this)
        var artwork = keyArt.refresh()
        var selectedArt = keyArt.next()
        val hero=FrameLayout(this) // intentionally transparent, not an image card
        val heroHeight=max(d(270),(resources.displayMetrics.heightPixels*0.57f).toInt())
        body.addView(hero,LinearLayout.LayoutParams(-1,heroHeight))
        val header=box().apply {gravity=Gravity.CENTER_VERTICAL;setPadding(d(8),d(6),d(8),0)}
        hero.addView(header,FrameLayout.LayoutParams(-1,d(38),Gravity.TOP))
        header.addView(label("HackBravia",21,white,"sans-serif-condensed").apply {setShadowLayer(d(3).toFloat(),0f,1f,Color.BLACK)},LinearLayout.LayoutParams(0,-2,1f))
        header.addView(TextClock(this).apply {format24Hour="HH:mm";format12Hour="h:mm a";textSize=18f;typeface=displayFont;setTextColor(color(white));setShadowLayer(d(3).toFloat(),0f,1f,Color.BLACK)})
        val copy=box(true).apply {gravity=Gravity.BOTTOM;setPadding(d(8),0,d(12),d(10))}
        hero.addView(copy,FrameLayout.LayoutParams(min(d(480),(resources.displayMetrics.widthPixels*0.51f).toInt()),-1,Gravity.BOTTOM or Gravity.START))
        val status=label("",12,muted).apply {setShadowLayer(d(4).toFloat(),0f,1f,Color.BLACK)}
        val titleText=label(selectedArt?.title ?: "HackBravia",32,white,"sans-serif-condensed").apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setShadowLayer(d(6).toFloat(),0f,2f,Color.BLACK)}
        val description=label("",15,muted).apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setShadowLayer(d(4).toFloat(),0f,1f,Color.BLACK)}
        copy.addView(status);copy.addView(titleText,LinearLayout.LayoutParams(-1,-2).apply{topMargin=d(4)});copy.addView(description,LinearLayout.LayoutParams(-1,-2).apply{topMargin=d(4);bottomMargin=d(9)})
        val heroAction=label("Siguiente portada",15,white,"sans-serif-condensed").apply {gravity=Gravity.CENTER;background=shape("#70101822","#50FFFFFF",12)}
        copy.addView(heroAction,LinearLayout.LayoutParams(d(150),d(34)))
        var active: PlaybackItem? = null
        val heroGeneration = java.util.concurrent.atomic.AtomicInteger()
        val artCache = android.util.LruCache<String, Bitmap>(2)
        var displayedArtKey: String? = null
        fun showHero(item: PlaybackItem?) {
            active = item
            val generation = heroGeneration.incrementAndGet()
            val art = selectedArt
            status.text = if (item == null) "Colección visual · rotación automática" else if(item.source=="dflix") "DFlix · fondo de colección" else "Reproducción reciente · fondo de colección"
            titleText.text = item?.label ?: art?.title ?: "Sin portadas instaladas"
            description.text = item?.let { current ->
                val app = apps.firstOrNull { it.activityInfo.packageName == current.owner }?.let(::appName)
                listOfNotNull(app, current.episodeLabel).joinToString(" · ")
            }.orEmpty()
            description.visibility = if (description.text.isEmpty()) View.GONE else View.VISIBLE
            val action = when {
                item == null -> "Siguiente portada"
                item.source == "dflix" -> if(item.position>0) "Continuar en DFlix" else "Ver en DFlix"
                runCatching { item.target(this) }.getOrNull() != null -> if (item.source == "watchNext") "Continuar" else "Abrir título"
                PlaybackHistory.sessionFor(this, item) != null -> "Continuar"
                else -> "Abrir aplicación"
            }
            heroAction.text = action
            heroAction.layoutParams.width = d(if (action.length > 15) 166 else 150)
            heroAction.requestLayout()
            // The background is always curated art, never a small or unreviewed playback thumbnail.
            if (art == null || displayedArtKey == art.key) return
            backgrounds.execute {
                if (generation != heroGeneration.get()) return@execute
                val bitmap = artCache.get(art.key) ?: keyArt.decode(art, 1920)?.also { bmp -> artCache.put(art.key, bmp) }
                runOnUiThread {
                    if (isDestroyed || isFinishing || generation != heroGeneration.get() || bitmap == null) return@runOnUiThread
                    if (displayedArtKey == art.key) return@runOnUiThread
                    heroArt.animate().cancel()
                    val previousDrawable = heroArt.drawable
                    if (previousDrawable != null) edgeArt.setImageDrawable(previousDrawable)
                    heroArt.alpha = if (previousDrawable == null) 1f else 0f
                    heroArt.setImageBitmap(bitmap)
                    displayedArtKey = art.key
                    if (previousDrawable != null) heroArt.animate().alpha(1f).setDuration(320L)
                        .withEndAction { edgeArt.setImageDrawable(null) }.start()
                }
            }
        }
        fun openItem(item: PlaybackItem) {
            if(item.source == "dflix") {
                bridgeActions.execute {
                    val opened = DFlixBridge.open(this, item)
                    if(!opened) runOnUiThread { if(!isDestroyed && !isFinishing) info("DFlix", "No se pudo abrir el título. Actualiza el catálogo o abre DFlix directamente.") }
                }
                return
            }
            val target = runCatching { item.target(this) }.getOrNull()
            if (target != null) {
                try {
                    startActivity(target)
                    return
                } catch (_: android.content.ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
            }
            val session = PlaybackHistory.sessionFor(this, item)
            if (session != null) {
                runCatching { session.transportControls.play() }
                val activity = session.sessionActivity
                if (activity != null && activity.creatorPackage == item.owner && runCatching { activity.send() }.isSuccess) return
            }
            launchApp(apps.firstOrNull { it.activityInfo.packageName == item.owner })
        }
        panel(heroAction, newRow()) {
            val item = active
            if (item != null) openItem(item)
            else {
                refreshArt?.invoke(false)
                selectedArt = keyArt.next()
                showHero(null)
                main.removeCallbacks(rotateArt)
                main.postDelayed(rotateArt, artIntervalMs)
            }
        }
        val heroFocus=heroAction.onFocusChangeListener
        heroAction.setOnFocusChangeListener { v,f->heroFocus?.onFocusChange(v,f); if(f && active != null)showHero(null) }
        showHero(null)
        fun rail(title:String,showTitle:Boolean=true):Pair<LinearLayout,MutableList<View>>{
            val head=box().apply{gravity=Gravity.CENTER_VERTICAL}
            head.addView(label(title,20,white,"sans-serif-condensed").apply{setShadowLayer(d(4).toFloat(),0f,1f,Color.BLACK)})
            if(showTitle) body.addView(head,LinearLayout.LayoutParams(-1,d(26)).apply{topMargin=d(12)})
            val strip=box().apply{setPadding(d(5),d(5),d(5),d(5))}
            val viewport=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;clipToPadding=false;clipChildren=false;addView(strip)}
            body.addView(viewport,LinearLayout.LayoutParams(-1,-2))
            val row=newRow();sectionTargets[title]=row
            return strip to row
        }
        fun addTile(strip:LinearLayout,row:MutableList<View>,title:String,subtitle:String,action:()->Unit){
            val card=box(true).apply{background=shape("#7C101923","#28FFFFFF",12);gravity=Gravity.CENTER_VERTICAL;setPadding(d(12),d(9),d(12),d(9))}
            card.addView(label(title,17,white,"sans-serif-condensed"));card.addView(label(subtitle,13,muted).apply{maxLines=2})
            strip.addView(card,LinearLayout.LayoutParams(d(222),d(92)).apply{marginEnd=d(12)})
            panel(card,row,action)
        }
        // Apple TV-style app grid: one focus row per visual line, no horizontal scroll.
        val appGrid = box(true).apply { setPadding(d(5), d(5), d(5), d(5)) }
        body.addView(appGrid, LinearLayout.LayoutParams(-1,-2))
        val gridAvailable = (resources.displayMetrics.widthPixels - d(64) - 2*d(24) - 2*d(5)).coerceAtLeast(d(1))
        val appGap = d(9)
        val columns = HomeNavigation.columns(gridAvailable,d(142),appGap)
        val appWidth = HomeNavigation.cardWidth(gridAvailable,columns,appGap)
        var appLine: LinearLayout? = null
        var appFocusRow: MutableList<View>? = null
        val prefs=getSharedPreferences("home",MODE_PRIVATE)
        val visible=prefs.getStringSet("appShortcuts",apps.map{it.activityInfo.packageName}.toSet()).orEmpty()
        val priority=listOf("DFlix","Netflix","Movistar","Prime Video","Disney","Max","YouTube","Spotify")
        for((appIndex,app) in apps.filter{it.activityInfo.packageName in visible}.sortedBy{a->priority.indexOfFirst{appName(a).contains(it,true)}.let{if(it<0)999 else it}}.withIndex()){
            if (appIndex % columns == 0) {
                val line = box()
                appGrid.addView(line,LinearLayout.LayoutParams(-1,-2).apply{if(appIndex>0)topMargin=appGap})
                appLine=line
                val focusRow = newRow()
                appFocusRow=focusRow
                if(appIndex==0)sectionTargets["Aplicaciones"]=focusRow
            }
            val card=FrameLayout(this).apply{background=shape("#7C101923","#28FFFFFF",12);clipToOutline=true;contentDescription=appName(app)}
            // Do not display opaque white/red Android TV banners as giant blocks.
            // Neutral wordmarks keep the platforms readable over the artwork.
            if(appName(app).contains("Netflix",true)) {
                val brand=runCatching {
                    val drawable=app.activityInfo.loadBanner(packageManager) ?: app.loadIcon(packageManager)
                    val bitmap=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0,0,320,180); drawable.draw(Canvas(bitmap))
                    val pixels=IntArray(320*180);bitmap.getPixels(pixels,0,320,0,0,320,180)
                    var left=320;var right=-1;var top=180;var bottom=-1
                    for(y in 0 until 180) for(x in 0 until 320){
                        val i=y*320+x;val c=pixels[i];val r=Color.red(c);val g=Color.green(c);val b=Color.blue(c)
                        if(Color.alpha(c)>100 && r>100 && r>g*1.6f && r>b*1.6f){
                            pixels[i]=Color.WHITE;left=min(left,x);right=max(right,x);top=min(top,y);bottom=max(bottom,y)
                        }else pixels[i]=Color.TRANSPARENT
                    }
                    if(right-left<12 || bottom-top<8 || (right-left)*(bottom-top)>320*180*0.9f) null
                    else {bitmap.setPixels(pixels,0,320,0,0,320,180);Bitmap.createBitmap(bitmap,left,top,right-left+1,bottom-top+1)}
                }.getOrNull()
                if(brand!=null)card.addView(ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setImageBitmap(brand);setPadding(d(22),d(18),d(22),d(18))},FrameLayout.LayoutParams(-1,-1))
                else card.addView(label("Netflix",20,white,"sans-serif-condensed").apply{gravity=Gravity.CENTER},FrameLayout.LayoutParams(-1,-1))
            } else {
                val inner=box(true).apply{gravity=Gravity.CENTER;setPadding(d(8),d(4),d(8),d(4))}
                inner.addView(ImageView(this).apply{setImageDrawable(app.loadIcon(packageManager));scaleType=ImageView.ScaleType.FIT_CENTER;alpha=.85f},LinearLayout.LayoutParams(d(34),d(34)))
                inner.addView(label(appName(app),13,white,"sans-serif-condensed").apply{maxLines=1;gravity=Gravity.CENTER;ellipsize=android.text.TextUtils.TruncateAt.END},LinearLayout.LayoutParams(-1,-2).apply{topMargin=d(4)})
                card.addView(inner,FrameLayout.LayoutParams(-1,-1))
            }
            val line = checkNotNull(appLine)
            line.addView(card,LinearLayout.LayoutParams(appWidth,d(76)).apply{if(appIndex%columns!=0)marginStart=appGap})
            panel(card,checkNotNull(appFocusRow)){launchApp(app)}
        }
        val resume=rail("Continuar viendo")
        addTile(resume.first,resume.second,"Consultando historial…","Solo reproducciones reales",::playbackSettings)
        // A separate row for each installed video service; rows exist even before metadata arrives.
        val platformRows = StreamingRows.platforms.mapNotNull { platform ->
            val installed = apps.filter { platform.matches(it.activityInfo.packageName, appName(it)) }
            if (installed.isEmpty()) null else Triple(platform, installed, rail("Continuar viendo · ${platform.title}"))
        }
        for ((platform, installed, section) in platformRows) {
            addTile(section.first, section.second, "Abrir ${platform.title}", "Consultando historial real…") { launchApp(installed.firstOrNull()) }
        }
        val ambient=rail("Ambientes cinematográficos")
        fun renderArtwork() {
            val focused = ambient.second.indexOfFirst { it.isFocused }
            ambient.first.removeAllViews()
            ambient.second.clear()
            for (art in artwork) {
                val card = FrameLayout(this).apply {
                    background = shape("#7C101923", "#28FFFFFF", 12)
                    clipToOutline = true
                    contentDescription = "Cambiar portada a ${art.title}"
                }
                val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                card.addView(thumb, FrameLayout.LayoutParams(-1, -1))
                card.addView(View(this).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.TRANSPARENT, color("#DD090A0C")))
                }, FrameLayout.LayoutParams(-1, d(52), Gravity.BOTTOM))
                card.addView(label(art.title, 16, white, "sans-serif-condensed").apply {
                    maxLines = 2
                    setPadding(d(10), 0, d(10), d(8))
                }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                ambient.first.addView(card, LinearLayout.LayoutParams(d(220), d(124)).apply { marginEnd = d(12) })
                panel(card, ambient.second) {
                    selectedArt = art
                    keyArt.select(art)
                    showHero(null)
                    main.removeCallbacks(rotateArt)
                    main.postDelayed(rotateArt, artIntervalMs)
                    focusContent(heroAction)
                    scroll.scrollTo(0, 0)
                }
                thumb.tag = art
            }
            if (focused >= 0) (ambient.second.getOrNull(focused) ?: heroAction).requestFocus()
        }
        val ambientViewport = ambient.first.parent as HorizontalScrollView
        fun loadVisibleArt() {
            if (isDestroyed || isFinishing || ambientViewport.width <= 0 ||
                ambientViewport.top > scroll.scrollY + scroll.height || ambientViewport.bottom < scroll.scrollY) return
            val start = ambientViewport.scrollX - d(240)
            val end = ambientViewport.scrollX + ambientViewport.width + d(240)
            for (card in ambient.second) {
                val thumb = (card as? FrameLayout)?.getChildAt(0) as? ImageView ?: continue
                val art = thumb.tag as? KeyArt.Cover ?: continue
                if (card.right < start || card.left > end) {
                    thumb.setImageDrawable(null)
                } else if (!pictures.isShutdown && thumb.drawable == null && thumb.getTag(R.id.keyart_loading) == null) {
                    thumb.setTag(R.id.keyart_loading, true)
                    pictures.execute {
                        val bitmap = runCatching { keyArt.decode(art, 348) }.getOrNull()
                        runOnUiThread {
                            if (!isDestroyed && thumb.isAttachedToWindow && card.right >= ambientViewport.scrollX - d(240) &&
                                card.left <= ambientViewport.scrollX + ambientViewport.width + d(240)) thumb.setImageBitmap(bitmap)
                            thumb.setTag(R.id.keyart_loading, null)
                        }
                    }
                }
            }
        }
        renderArtwork()
        ambientViewport.setOnScrollChangeListener { _, _, _, _, _ -> loadVisibleArt() }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> loadVisibleArt() }
        refreshArt = { rotate ->
            val updated = keyArt.refresh()
            val old = selectedArt
            if (updated != artwork) {
                artwork = updated
                renderArtwork()
                ambientViewport.post { loadVisibleArt() }
            }
            selectedArt = if (rotate || old?.file !in updated.map { it.file }) keyArt.next()
                else updated.firstOrNull { it.file == old?.file }
            if (selectedArt != old) showHero(active)
        }
        val youtube=rail("Últimas de tus suscripciones · YouTube")
        addTile(youtube.first,youtube.second,"Vincular YouTube","Autorizar y sincronizar cuenta"){accountSettings("youtube")}
        val spotify=rail("Lanzamientos de artistas seguidos · Spotify")
        addTile(spotify.first,spotify.second,"Vincular Spotify","Autorizar y sincronizar cuenta"){accountSettings("spotify")}
        val dflix=rail("DFlix · Mi catálogo")
        addTile(dflix.first,dflix.second,"DFlix","Comprobando conexión…"){if(!DFlixBridge.settings(this))launchApp(appFor("DFlix"))}
        val newsRows=listOf("movies" to "Últimas películas","series" to "Últimas series","episodes" to "Nuevos episodios").associate { (id,name) ->
            val pair=rail(name);addTile(pair.first,pair.second,"Consultando JustWatch España","Novedades de catálogo"){refreshFeeds?.invoke()};id to pair
        }
        val feedShown=mutableMapOf<String,FeedSnapshot>()
        val feedArtLoaders=mutableMapOf<String,()->Unit>()
        fun renderFeed(id:String,section:Pair<LinearLayout,MutableList<View>>,snapshot:FeedSnapshot){
            if(feedShown[id]==snapshot)return
            val focusIndex=section.second.indexOfFirst { it.isFocused }
            val focusKey=section.second.getOrNull(focusIndex)?.tag
            feedShown[id]=snapshot;section.first.removeAllViews();section.second.clear()
            val account=id in setOf("youtube","spotify")
            fun addAccountAction(){addTile(section.first,section.second,if(id=="youtube")"Vincular / actualizar YouTube" else "Vincular / actualizar Spotify",snapshot.status){accountSettings(id)}}
            if(account && snapshot.cards.isEmpty())addAccountAction()
            val pendingArt=mutableListOf<Triple<View,ImageView,String>>()
            val queued=mutableSetOf<View>()
            fun loadFeedArt(){
                if(isDestroyed||isFinishing||pictures.isShutdown)return
                for((card,image,url) in pendingArt){
                    if(!card.isAttachedToWindow||!card.getGlobalVisibleRect(Rect())||!queued.add(card))continue
                    pictures.execute{val bitmap=runCatching{loadPoster(Uri.parse(url),435)}.getOrNull();runOnUiThread{if(!isDestroyed&&image.isAttachedToWindow&&bitmap!=null)image.setImageBitmap(bitmap)}}
                }
            }
            if(!account && snapshot.cards.isEmpty())addTile(section.first,section.second,"JustWatch España",snapshot.status){open(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.justwatch.com/es/nuevo")))}
            for(item in snapshot.cards.take(24)){
                val card=FrameLayout(this).apply {background=shape("#7C101923","#28FFFFFF",12);clipToOutline=true;contentDescription=item.title}
                card.tag=item.id
                val image=ImageView(this).apply{scaleType=if(id=="spotify") ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP}
                card.addView(image,FrameLayout.LayoutParams(-1,-1))
                card.addView(View(this).apply{background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(Color.TRANSPARENT,color("#F0090A0C")))},FrameLayout.LayoutParams(-1,d(75),Gravity.BOTTOM))
                val copy=box(true).apply{setPadding(d(9),0,d(9),d(8))}
                copy.addView(label(item.title,16,white).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END})
                copy.addView(label(item.detail,12,muted).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
                card.addView(copy,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
                section.first.addView(card,LinearLayout.LayoutParams(d(220),d(124)).apply{marginEnd=d(12)})
                panel(card,section.second){
                    val uri=Uri.parse(item.url)
                    val pkg=if(id=="youtube")appFor("YouTube")?.activityInfo?.packageName else if(id=="spotify")appFor("Spotify")?.activityInfo?.packageName else null
                    val intent=Intent(Intent.ACTION_VIEW,uri)
                    if(pkg!=null)intent.setPackage(pkg)
                    try{startActivity(intent)}catch(_:android.content.ActivityNotFoundException){open(Intent(Intent.ACTION_VIEW,uri))}catch(_:SecurityException){info("Acceso restringido","La plataforma no permite este enlace.")}
                }
                item.image?.let{u->pendingArt.add(Triple(card,image,u))}
            }
            if(account && snapshot.cards.isNotEmpty())addAccountAction()
            feedArtLoaders[id]=::loadFeedArt
            (section.first.parent as? HorizontalScrollView)?.setOnScrollChangeListener{_,_,_,_,_->loadFeedArt()}
            section.first.post{loadFeedArt()}
            if (focusIndex >= 0) {
                val focused=focusKey?.let { key -> section.second.firstOrNull { it.tag == key } }
                    ?: section.second.getOrNull(focusIndex.coerceAtMost(section.second.lastIndex))
                focusContent(focused)
            }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> loadVisibleArt();feedArtLoaders.values.forEach{it()} }
        var feedBusy = false
        var newsBusy = false
        var lastNewsAttempt: Long? = null
        var lastNews = emptyList<StreamingNewsItem>()
        refreshFeeds = {
            if (!feedBusy && !feedReader.isShutdown) {
                feedBusy = true
                feedReader.execute {
                    val y = OnlineFeeds.account(this, "youtube")
                    val sp = OnlineFeeds.account(this, "spotify")
                    runOnUiThread {
                        feedBusy = false
                        if (!isDestroyed && !isFinishing) {
                            renderFeed("youtube", youtube, y)
                            renderFeed("spotify", spotify, sp)
                        }
                    }
                }
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (!newsBusy && !newsReader.isShutdown &&
                (lastNewsAttempt?.let { now - it >= 30 * 60 * 1000L } != false)) {
                newsBusy = true
                lastNewsAttempt = now
                newsReader.execute {
                    val result = runCatching { OnlineFeeds.news() }
                    runOnUiThread {
                        newsBusy = false
                        if (!isDestroyed && !isFinishing) {
                            result.onSuccess { lastNews = it }
                            val message = if (result.isSuccess) "Sin incorporaciones publicadas en esta consulta"
                                else "Fuente temporalmente no disponible; pulsa para abrir JustWatch"
                            newsRows.forEach { (id, row) ->
                                renderFeed(id, row, FeedSnapshot(OnlineFeeds.newsSection(lastNews, id), message))
                            }
                        }
                    }
                }
            }
        }
        val inputs=rail("Entradas y sistema")
        addTile(inputs.first,inputs.second,"HDMI · PS5 / PC","Selector de entradas"){chooseInput()}
        addTile(inputs.first,inputs.second,"Ajustes","Configuración de HackBravia"){settings()}
        fun go(title:String){sectionTargets[title]?.firstOrNull()?.requestFocus() ?: focusContent(heroAction)}
        val links=listOf<Pair<String,()->Unit>>("⌂" to {focusContent(heroAction)},"▣" to {go("Continuar viendo")},"▶" to {go("Últimas de tus suscripciones · YouTube")},"♫" to {go("Lanzamientos de artistas seguidos · Spotify")},"▤" to {go("DFlix · Mi catálogo")},"▱" to {chooseInput()},"⚙" to {settings()})
        for((i,link) in links.withIndex()){
            val nav=label(link.first,25,white).apply{gravity=Gravity.CENTER;isFocusable=true;isClickable=true;contentDescription=listOf("Inicio","Continuar viendo","YouTube","Spotify","DFlix","Entradas HDMI","Ajustes")[i];background=shape("#00000000","#00000000",12)}
            sidebar.addView(nav,LinearLayout.LayoutParams(-1,d(48)).apply{bottomMargin=d(5)});navigation.add(nav)
            nav.setOnClickListener{link.second()};nav.setOnFocusChangeListener{_,focused->nav.background=if(focused)shape("#55FFFFFF","#B0FFFFFF",12) else shape("#00000000","#00000000",12)}
        }
        val shown = mutableMapOf<String,List<PlaybackItem>>()
        val shownStatus = mutableMapOf<String,String>()
        var historyGeneration = 0
        fun renderHistory(items: List<PlaybackItem>, message: String, key: String, resume: Pair<LinearLayout,MutableList<View>>,
                          emptyAction: (() -> Unit)? = null, emptyTitle: String = "Sin reproducciones detectadas") {
            if (shown[key] == items && (items.isNotEmpty() || shownStatus[key] == message)) return
            // Refresh again after leaving a focused row; don't destroy the selected view while navigating.
            if (shown.containsKey(key) && resume.second.any { it.isFocused }) return
            shown[key] = items
            shownStatus[key] = message
            val focusIndex = resume.second.indexOfFirst { it.isFocused }
            val focusKey = resume.second.getOrNull(focusIndex)?.tag
            resume.first.removeAllViews()
            resume.second.clear()
            if (items.isEmpty()) {
                if(key=="dflix") addTile(resume.first,resume.second,if(message=="DFlix conectado") "No hay títulos disponibles" else "Conectar DFlix",message){if(!DFlixBridge.settings(this))launchApp(appFor("DFlix"))}
                else addTile(resume.first, resume.second, emptyTitle, message, emptyAction ?: ::playbackSettings)
            }
            val queuedPosters = mutableSetOf<String>()
            val posterRequests = mutableListOf<Pair<View, () -> Unit>>()
            val viewport = resume.first.parent as? HorizontalScrollView
            fun loadVisiblePosters() {
                val left = (viewport?.scrollX ?: 0) - d(240)
                val right = (viewport?.scrollX ?: 0) + (viewport?.width?.takeIf{it>0} ?: resources.displayMetrics.widthPixels) + d(240)
                for ((card, load) in posterRequests) if(card.right>=left && card.left<=right)load()
            }
            for (item in items) {
                val card = FrameLayout(this).apply {
                    background = shape("#7C101923", "#28FFFFFF", 12)
                    clipToOutline = true
                    contentDescription = listOfNotNull(item.label, item.episodeLabel).joinToString(" · ")
                    tag = item.focusKey
                }
                val poster = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                card.addView(poster, FrameLayout.LayoutParams(-1, -1))
                val app = apps.firstOrNull { it.activityInfo.packageName == item.owner }
                app?.let {
                    poster.setImageDrawable(it.loadIcon(packageManager))
                    poster.setPadding(d(85), d(12), d(85), d(45))
                }
                card.addView(View(this).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.TRANSPARENT, color("#EF090A0C")))
                }, FrameLayout.LayoutParams(-1, d(65), Gravity.BOTTOM))
                val copy = box(true).apply { setPadding(d(9), 0, d(9), d(8)) }
                copy.addView(label(item.label, 16, white, "sans-serif-condensed").apply {
                    maxLines = if (item.episodeLabel == null) 2 else 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                val cardDetail = listOfNotNull(app?.let(::appName),item.episodeLabel).joinToString(" · ")
                cardDetail.takeIf{it.isNotBlank()}?.let { detail -> copy.addView(label(detail, 12, muted).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }) }
                card.addView(copy, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = d(5) })
                val fraction = item.percent?.let { it / 100.0 } ?: if (item.position >= 0 && item.duration > 0) item.position.toDouble() / item.duration else null
                if (fraction != null && fraction > 0) {
                    val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 1000
                        this.progress = (fraction * 1000).toInt().coerceIn(0, 1000)
                        progressTintList = android.content.res.ColorStateList.valueOf(color("#EBF0F5"))
                        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(color("#595B60"))
                        contentDescription = "Progreso de reproducción registrado"
                    }
                    card.addView(progress, FrameLayout.LayoutParams(-1, d(5), Gravity.BOTTOM).apply {
                        leftMargin = d(8); rightMargin = d(8); bottomMargin = d(3)
                    })
                }
                resume.first.addView(card, LinearLayout.LayoutParams(d(220), d(124)).apply { marginEnd = d(12) })
                panel(card, resume.second) { openItem(item) }
                val previous = card.onFocusChangeListener
                card.setOnFocusChangeListener { view, focused ->
                    previous?.onFocusChange(view, focused)
                    if (focused) showHero(item)
                }
                item.image?.let { uri ->
                    val load: () -> Unit = {
                        if(!isDestroyed && !isFinishing && !pictures.isShutdown && queuedPosters.add(item.focusKey)) pictures.execute {
                            val bitmap = runCatching { loadPoster(uri, 435) }.getOrNull()
                            runOnUiThread {
                                if (!isDestroyed && poster.isAttachedToWindow && bitmap != null) {
                                    poster.setPadding(0, 0, 0, 0)
                                    poster.scaleType = if (bitmap.width >= bitmap.height) ImageView.ScaleType.CENTER_CROP
                                        else ImageView.ScaleType.FIT_CENTER
                                    poster.setImageBitmap(bitmap)
                                } else if(bitmap==null) queuedPosters.remove(item.focusKey)
                            }
                        }
                    }
                    posterRequests.add(card to load)
                }
            }
            viewport?.setOnScrollChangeListener { _, _, _, _, _ -> loadVisiblePosters() }
            viewport?.post { if(!isDestroyed && shown[key]==items) loadVisiblePosters() }
            if (focusIndex >= 0) {
                val target = resume.second.firstOrNull { it.tag == focusKey }
                    ?: resume.second.getOrNull(focusIndex.coerceAtMost(resume.second.lastIndex))
                if (!focusContent(target)) resume.first.post { if (!isDestroyed && currentFocus == null) focusContent(resume.second.firstOrNull()) }
            }
        }
        var nativeHistory = emptyList<PlaybackItem>()
        var directHistory = emptyList<PlaybackItem>()
        var directStatus = "DFlix: comprobando conexión"
        var bridgeLoading = false
        fun renderCombined() {
            val combined = mergeDFlix(nativeHistory, directHistory)
            renderHistory(combined.take(32), PlaybackLibrary.status(this)+" · "+directStatus,"history",resume)
            for ((platform, installed, section) in platformRows) {
                val owners = installed.map { it.activityInfo.packageName }.toSet()
                val items = StreamingRows.forOwners(combined, owners, { it.owner }, { it.lastPlayed }, 8)
                val message = when {
                    platform.id == "dflix" -> if (directStatus == "DFlix conectado") "Sin reproducciones pendientes publicadas" else directStatus
                    !PlaybackLibrary.enabled(this) -> "Detección multimedia sin autorizar"
                    !PlaybackHistory.connected -> "Servicio de detección sin conexión"
                    else -> "Android aún no ha recibido un título de ${platform.title}"
                }
                renderHistory(items, message, "platform:${platform.id}", section,
                    emptyAction = { launchApp(installed.firstOrNull()) }, emptyTitle = "Abrir ${platform.title}")
            }
        }
        refreshHistory = {
            val generation = ++historyGeneration
            historyReader.execute {
                val items = runCatching { PlaybackLibrary.recent(this) }.getOrElse {
                    android.util.Log.w("HackBravia", "No se pudo consultar el historial", it); emptyList()
                }
                runOnUiThread {
                    if (!isDestroyed && !isFinishing && generation == historyGeneration) {
                        nativeHistory = items
                        renderCombined()
                    }
                }
            }
        }
        refreshDFlix = {
            if(!bridgeLoading) {
                bridgeLoading = true
                bridgeReader.execute {
                    val direct = runCatching { DFlixBridge.read(this) }.getOrElse {
                        DFlixBridge.Result(emptyList(),emptyList(),"DFlix: conexión no disponible")
                    }
                    runOnUiThread {
                        bridgeLoading = false
                        if (!isDestroyed && !isFinishing) {
                            directHistory = direct.recent
                            directStatus = direct.status
                            renderCombined()
                            renderHistory(direct.catalogue,direct.status,"dflix",dflix)
                        }
                    }
                }
            }
        }
        state?.getIntArray("positions")?.forEachIndexed{i,n->positions[i]=n}
        val r=state?.getInt("row",0)?:0
        (rows.getOrNull(r)?.getOrNull(positions[r]?:0)?:heroAction).requestFocus()
    }
    private fun mergeDFlix(native: List<PlaybackItem>, direct: List<PlaybackItem>): List<PlaybackItem> {
        val result = direct + native.filterNot { old -> direct.any { it.matches(old) ||
            (old.owner==it.owner && old.mediaId!=null && old.mediaId==it.mediaId) } }
        return result.sortedByDescending { it.lastPlayed }
    }
    override fun onSaveInstanceState(out:Bundle){
        super.onSaveInstanceState(out)
        out.putInt("row",rows.indexOfFirst {it.contains(currentFocus)}.coerceAtLeast(0))
        out.putIntArray("positions",IntArray(rows.size){positions[it] ?: 0})
    }
}
