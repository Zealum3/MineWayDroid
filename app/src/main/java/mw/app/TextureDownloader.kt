package mw.app

import mw.core.TextureSet
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads the official client .jar from Mojang's servers (on the user's request, to the user's device)
 * and extracts the block textures from it. Nothing from Mojang is bundled with the app.
 */
object TextureDownloader {
    private const val MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

    class Result(val version: String, val textures: TextureSet)

    /** Latest release id from Mojang's manifest (small request, used for the update check). */
    fun latestVersion(): String = JSONObject(getText(MANIFEST)).getJSONObject("latest").getString("release")

    fun download(progress: (String) -> Unit): Result {
        progress("Список версий…")
        val manifest = JSONObject(getText(MANIFEST))
        val id = manifest.getJSONObject("latest").getString("release")
        val versions = manifest.getJSONArray("versions")
        var url: String? = null
        for (i in 0 until versions.length()) {
            val v = versions.getJSONObject(i)
            if (v.getString("id") == id) { url = v.getString("url"); break }
        }
        if (url == null) throw Exception("Версия $id не найдена в списке Mojang")
        progress("Данные версии $id…")
        val jarUrl = JSONObject(getText(url)).getJSONObject("downloads").getJSONObject("client").getString("url")
        progress("Скачивание клиента $id (около 30 МБ)…")
        val ts = open(jarUrl).inputStream.buffered().use { TextureSet.fromZip(it) }
        if (ts.size() == 0) throw Exception("В клиенте $id не найдены текстуры блоков")
        return Result(id, ts)
    }

    private fun open(u: String): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent", "MinewaysMobile")
        return c
    }

    private fun getText(u: String): String = open(u).inputStream.bufferedReader().use { it.readText() }
}
