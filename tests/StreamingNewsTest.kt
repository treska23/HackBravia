package com.hackbravia.home
import java.time.LocalDate
fun main(){
    val date=LocalDate.parse("2026-12-11")
    fun ref(id:String)=mapOf("type" to "id","id" to id)
    fun bucket(day:String,pkg:String,country:String="ES")="newTitles({\"country\":\"$country\",\"date\":\"$day\",\"filter\":{\"packages\":[\"$pkg\"]},\"pageType\":\"NEW\"})"
    val cache=mapOf<String,Any?>(
        "ROOT_QUERY" to mapOf(bucket("2026-12-11","nfx") to ref("new"),bucket("2026-12-10","nfx") to ref("old"),bucket("2026-12-12","nfx") to ref("future"),bucket("2026-12-11","nfx","US") to ref("future")),
        "Package:netflix" to mapOf("shortName" to "nfx","clearName" to "Netflix"),
        "new" to mapOf("edges" to listOf(ref("e1"),ref("e1"),ref("e2"),ref("rent"))),
        "old" to mapOf("edges" to listOf(ref("e3"))),"future" to mapOf("edges" to listOf(ref("e4"))),
        "e1" to mapOf("node" to ref("m1"),"newOffer" to mapOf("monetizationType" to "FLATRATE")),
        "e2" to mapOf("node" to ref("season"),"newOffer" to mapOf("newElementCount" to 2,"monetizationType" to "FLATRATE")),
        "e3" to mapOf("node" to ref("m2")),"e4" to mapOf("node" to ref("m3")),"rent" to mapOf("node" to ref("m3"),"newOffer" to mapOf("monetizationType" to "RENT")),
        "m1" to mapOf("id" to "tm1","__typename" to "Movie","content({})" to ref("c1")),
        "m2" to mapOf("id" to "tm2","__typename" to "Movie","content({})" to ref("c2")),
        "m3" to mapOf("id" to "tm3","__typename" to "Movie","content({})" to ref("c3")),
        "season" to mapOf("id" to "tss1","__typename" to "Season","show" to ref("show"),"content({})" to ref("sc")),
        "show" to mapOf("content({})" to ref("pc")),"pc" to mapOf("title" to "Serie"),
        "sc" to mapOf("title" to "Temporada 2","seasonNumber" to 2,"fullPath" to "/es/serie/serie/temporada-2"),
        "c1" to mapOf("title" to "Pelicula 1","fullPath" to "/es/pelicula/uno","posterUrl" to "/poster/uno/{profile}/{format}"),
        "c2" to mapOf("title" to "Pelicula 2","fullPath" to "/es/pelicula/dos"),
        "c3" to mapOf("title" to "Pelicula 3","fullPath" to "/es/pelicula/tres"))
    val result=StreamingNewsParser.parse(mapOf("defaultClient" to cache),date)
    check(result.size==3);check(result.first().title=="Pelicula 1");check(result.last().title=="Pelicula 2")
    check(result.first().poster=="https://images.justwatch.com/poster/uno/s332/jpg")
    check(StreamingNewsParser.section(result,"movies",date).size==2)
    check(StreamingNewsParser.section(result,"episodes",date).single().title=="Serie · Temporada 2")
    check(StreamingNewsParser.platform("azp","Amazon Channel") == null)
    check(StreamingNewsParser.extractState("<script>window.__APOLLO_STATE__ = {\"x\":\"}\\\"{\"};</script>")=="{\"x\":\"}\\\"{\"}")
    val payload = listOf(
        listOf("ShallowReactive", 1), mapOf("data" to 2), listOf("ShallowReactive", 3),
        mapOf("apollo:default" to 4), mapOf("ROOT_QUERY" to 5),
        mapOf("newTitles" to 6), mapOf("totalCount" to 7, "edges" to 8, "cycle" to 6),
        2, emptyList<Any?>()
    )
    val restored = checkNotNull(StreamingNewsParser.nuxtApollo(payload))
    val timeline = (restored["ROOT_QUERY"] as Map<*, *>)["newTitles"] as Map<*, *>
    check(timeline["totalCount"] == 2 && timeline["edges"] == emptyList<Any?>() && timeline["cycle"] == null)
    check(StreamingNewsParser.extractNuxt("<script type='application/json' id='__NUXT_DATA__'>[1]</script>") == "[1]")
    println("OK: timeline parser, Spain, dates, duplicates, rentals, season, poster URL and JS state extraction (synthetic fixture)")
}
