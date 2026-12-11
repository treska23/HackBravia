package com.hackbravia.home

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/** Reads only the explicit DFlix bridge. No PC credentials and no notification permission required. */
internal object DFlixBridge {
    const val OWNER = "es.local.netflix.tv"
    private val base = Uri.parse("content://es.local.netflix.tv.hackbravia")
    data class Result(val recent: List<PlaybackItem>, val catalogue: List<PlaybackItem>, val status: String)
    fun settings(context: Context): Boolean = runCatching {
        if(context.packageManager.resolveContentProvider(base.authority!!,0)?.packageName != OWNER) return false
        context.startActivity(Intent("es.local.netflix.tv.HACKBRAVIA_CONFIG")
            .setClassName(OWNER,"es.local.netflix.tv.MainActivity"))
    }.isSuccess
    fun open(context: Context, item: PlaybackItem): Boolean = runCatching {
        val id = item.mediaId ?: return false
        val reply = context.contentResolver.call(base,"play",id,null) ?: return false
        val intent = reply.getParcelable<PendingIntent>("intent") ?: return false
        if (intent.creatorPackage != OWNER) return false
        intent.send()
        true
    }.getOrDefault(false)
    fun read(context: Context): Result {
        val provider = context.packageManager.resolveContentProvider(base.authority!!,0)
        if (provider?.packageName != OWNER) return Result(emptyList(),emptyList(),"DFlix instalado sin puente de catálogo; actualizar DFlix (no Netflix)")
        val status = runCatching { context.contentResolver.call(base,"status",null,null) }.getOrNull()
            ?: return Result(emptyList(),emptyList(),"No se puede consultar DFlix")
        if (!status.getBoolean("enabled")) return Result(emptyList(),emptyList(),"Autoriza compartir el catálogo en DFlix")
        if (!status.getBoolean("paired")) return Result(emptyList(),emptyList(),"DFlix no está conectado al PC")
        fun readSection(section: String): List<PlaybackItem> {
            return context.contentResolver.query(base.buildUpon().appendPath(section).build(),null,null,null,null)?.use { c ->
                buildList {
                    while(c.moveToNext() && size<32) {
                        val id=c.getString(c.getColumnIndexOrThrow("media_id")) ?: continue
                        val title=c.getString(c.getColumnIndexOrThrow("title")) ?: continue
                        if(id.isBlank()||title.isBlank())continue
                        val image=c.getString(c.getColumnIndexOrThrow("image"))?.takeIf{it.isNotBlank()}?.let(Uri::parse)
                            ?.takeIf { it.scheme=="content" && it.authority==base.authority }
                        add(PlaybackItem(OWNER,title,mediaId=id,kind=c.getString(c.getColumnIndexOrThrow("kind")),
                            episode=c.getString(c.getColumnIndexOrThrow("subtitle"))?.takeIf{it.isNotBlank()},image=image,
                            position=c.getLong(c.getColumnIndexOrThrow("position")),duration=c.getLong(c.getColumnIndexOrThrow("duration")),
                            lastPlayed=c.getLong(c.getColumnIndexOrThrow("last_played")),source="dflix",percent=c.getDouble(c.getColumnIndexOrThrow("percent")).takeIf{it in 0.0..100.0}))
                    }
                }
            }.orEmpty()
        }
        val recent=runCatching { readSection("recent") }
        val catalog=runCatching { readSection("catalogue") }
        if(recent.isFailure||catalog.isFailure)Log.w(PlaybackLibrary.TAG,"DFlix bridge: PC catalogue unavailable or partial")
        return Result(recent.getOrDefault(emptyList()),catalog.getOrDefault(emptyList()),
            if(recent.isFailure||catalog.isFailure) "DFlix: PC sin respuesta o catálogo no disponible" else "DFlix conectado")
    }
}
