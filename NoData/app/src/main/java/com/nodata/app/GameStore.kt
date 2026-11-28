package com.nodata.app

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class GameInfo(
    val id: String, val nameEn: String, val nameAr: String, val version: Int,
    val minPlayers: Int, val maxPlayers: Int, val bot: Boolean, val entry: String,
    val dictionary: String, val files: Map<String, String>, val dir: File,
    val engine: String = "web", val solo: Boolean = false
) {
    fun title(lang: String) = if (lang == "ar" && nameAr.isNotEmpty()) nameAr else nameEn
}

/**
 * Game packages are zip files: manifest.json + main.js + dictionary.json + assets.
 * They are unzipped into <files>/games/<id>/ and loaded by id. Every file listed in
 * manifest "files" is checked against its SHA-256 before it is handed to a game.
 */
object GameStore {
    private val ID = Regex("^[a-z0-9_]{1,32}$")
    private fun root(c: Context) = File(c.filesDir, "games")

    fun installBundled(c: Context, force: Boolean = false) {
        c.assets.list("packages")?.filter { it.endsWith(".zip") }?.forEach { n ->
            try { c.assets.open("packages/$n").use { install(c, it, force) } } catch (e: Exception) { android.util.Log.w("NoData", "install $n failed: $e") }
        }
    }

    fun install(c: Context, ins: InputStream, force: Boolean = false): GameInfo? {
        val bytes = ins.readBytes()
        var manifest: JSONObject? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "manifest.json") manifest = JSONObject(z.readBytes().toString(Charsets.UTF_8))
            }
        }
        val m = manifest ?: return null
        val id = m.getString("id")
        if (!ID.matches(id)) return null
        val target = File(root(c), id)
        val old = parse(File(target, "manifest.json"))
        if (!force && old != null && old.version >= m.optInt("version", 1)) return old
        val tmp = File(root(c), ".tmp-$id")
        tmp.deleteRecursively(); tmp.mkdirs()
        val canon = tmp.canonicalPath + File.separator
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val f = File(tmp, e.name)
                if (!f.canonicalPath.startsWith(canon)) continue // zip-slip guard
                f.parentFile?.mkdirs()
                f.writeBytes(z.readBytes())
            }
        }
        target.deleteRecursively()
        tmp.renameTo(target)
        return parse(File(target, "manifest.json"))
    }

    private fun parse(mf: File): GameInfo? = try {
        val m = JSONObject(mf.readText())
        val names = m.optJSONObject("name") ?: JSONObject()
        val files = HashMap<String, String>()
        m.optJSONObject("files")?.let { o -> o.keys().forEach { k -> files[k] = o.getString(k) } }
        GameInfo(
            m.getString("id"), names.optString("en", m.getString("id")), names.optString("ar", ""),
            m.optInt("version", 1), m.optInt("minPlayers", 1), m.optInt("maxPlayers", 2), m.optBoolean("bot", false),
            m.optString("entry", "main.js"), m.optString("dictionary", "dictionary.json"), files, mf.parentFile!!,
            m.optString("engine", "web"), m.optBoolean("solo", false)
        )
    } catch (e: Exception) { null }

    fun list(c: Context): List<GameInfo> =
        (root(c).listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { parse(File(it, "manifest.json")) }.sortedBy { it.id }

    fun get(c: Context, id: String): GameInfo? =
        if (ID.matches(id)) parse(File(File(root(c), id), "manifest.json")) else null

    /** Reads a file of the package. Rejects paths outside the package and files whose hash does not match. */
    fun read(info: GameInfo, path: String): ByteArray? {
        val f = File(info.dir, path)
        val base = info.dir.canonicalPath + File.separator
        if (!f.canonicalPath.startsWith(base) || !f.isFile) return null
        val data = f.readBytes()
        val want = info.files[path.trimStart('/')]
        if (want != null) {
            val got = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
            if (got != want) return null
        }
        return data
    }
}
