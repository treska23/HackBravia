package com.hackbravia.home

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.net.URL

internal data class FeedCard(val id:String,val title:String,val detail:String,val url:String,val image:String?)
internal data class FeedSnapshot(val cards:List<FeedCard>,val status:String)
internal object OnlineFeeds {
    private fun readText(url:String):String {
        val c=URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
        c.connectTimeout=6000; c.readTimeout=9000; c.instanceFollowRedirects=false
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
        c.setRequestProperty("Accept-Language","es-ES,es;q=0.9")
        try {
            check(c.responseCode==200){"HTTP ${c.responseCode}"}
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                val b=StringBuilder(); val buf=CharArray(8192)
                while(true){val n=r.read(buf);if(n<0)break; check(b.length+n<=12_000_000){"Respuesta demasiado grande"}; b.append(buf,0,n)};b.toString()
            }
        } finally { c.disconnect() }
    }
    private fun unpack(v:Any?):Any? = when(v){
        is JSONObject -> v.keys().asSequence().associateWith { unpack(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { unpack(v.get(it)) }
        JSONObject.NULL -> null
        else -> v
    }
    @Suppress("UNCHECKED_CAST")
    fun news():List<StreamingNewsItem> {
        val html=readText("https://www.justwatch.com/es/nuevo")
        val legacy = StreamingNewsParser.extractState(html)?.let { unpack(JSONObject(it)) as? Map<String, Any?> }
        val state = legacy ?: StreamingNewsParser.extractNuxt(html)?.let {
            val payload = unpack(JSONArray(it)) as List<Any?>
            StreamingNewsParser.nuxtApollo(payload)
        } ?: error("La fuente no ha publicado datos reconocibles")
        return StreamingNewsParser.parse(state,today())
    }
    fun today()=LocalDate.now(ZoneId.of("Europe/Madrid"))
    fun newsSection(items:List<StreamingNewsItem>,section:String):List<FeedCard> = StreamingNewsParser.section(items,section,today()).map {
        FeedCard(it.id+it.platform+it.date,it.title,"${it.date} · ${it.provider}" + if(it.subscription) "" else " · modalidad sin verificar",it.url,it.poster)
    }
    fun account(context:Context,kind:String):FeedSnapshot {
        require(kind in setOf("youtube","spotify"))
        val file=context.filesDir.resolve("feed-$kind.json")
        if(!file.isFile)return FeedSnapshot(emptyList(),"Vincula tu cuenta desde el PC")
        return runCatching {
            require(file.length()<=2_000_000)
            val json=JSONObject(file.readText())
            require(json.getInt("schema")==1 && json.getString("service")==kind)
            val a=json.getJSONArray("items")
            val cards=(0 until minOf(a.length(),100)).mapNotNull { i ->
                val j=a.getJSONObject(i);val url=j.getString("url")
                if(kind=="youtube" && !Regex("https://www\\.youtube\\.com/watch\\?v=[A-Za-z0-9_-]{11}").matches(url))return@mapNotNull null
                if(kind=="spotify" && !Regex("https://open\\.spotify\\.com/album/[A-Za-z0-9]+").matches(url))return@mapNotNull null
                FeedCard(j.getString("id"),j.getString("title").take(200),j.getString("detail").take(200),url,j.optString("image").takeIf{it.startsWith("https://i.ytimg.com/")||it.startsWith("https://i.scdn.co/")})
            }
            FeedSnapshot(cards,"Sincronizado: ${json.optString("updated")} · ${json.optString("status")}")
        }.getOrElse { FeedSnapshot(emptyList(),"No se puede leer la sincronización. Repite VINCULAR-CUENTAS.cmd") }
    }
}
