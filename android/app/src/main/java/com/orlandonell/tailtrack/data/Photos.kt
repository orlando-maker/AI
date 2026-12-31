package com.orlandonell.tailtrack.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.orlandonell.tailtrack.model.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.max

/** User photos (aircraft, profile) live in app-private storage, downscaled so they stay small. */
object Photos {
    private fun dir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }
    fun file(context: Context, name: String?): File? = name?.let { File(dir(context), it) }?.takeIf { it.exists() }

    suspend fun saveFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            saveBytes(context, bytes)
        }.getOrNull()
    }

    fun saveBytes(context: Context, bytes: ByteArray): String? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val scale = 1600f / max(bmp.width, bmp.height)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        val name = newId() + ".jpg"
        File(dir(context), name).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return name
    }

    fun delete(context: Context, name: String?) { file(context, name)?.delete() }
}

data class OpenImageResult(val id: String, val title: String, val thumbnailUrl: String, val fullUrl: String, val license: String, val source: String?) {
    val licenseBadge: String get() = if (license.equals("pdm", true)) "Public Domain" else "CC0"
}

class OpenverseRateLimited : Exception("Openverse is rate-limiting anonymous searches — try again in a minute.")

/** Openverse image search, restricted to licenses that require no attribution (CC0 and public domain). */
class OpenImageClient(private val http: OkHttpClient = AdsbClient.defaultHttp()) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(query: String, pageSize: Int = 20): List<OpenImageResult> = withContext(Dispatchers.IO) {
        val url = okhttp3.HttpUrl.Builder().scheme("https").host("api.openverse.org").addPathSegments("v1/images/")
            .addQueryParameter("q", query).addQueryParameter("license", "cc0,pdm").addQueryParameter("page_size", pageSize.toString()).build()
        http.newCall(Request.Builder().url(url).header("User-Agent", AdsbClient.USER_AGENT).build()).execute().use { r ->
            if (r.code == 429) throw OpenverseRateLimited()
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val root = json.parseToJsonElement(r.body!!.string()).jsonObject
            (root["results"] as? JsonArray ?: JsonArray(emptyList())).mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val license = s("license")?.takeIf { it.lowercase() in listOf("cc0", "pdm") } ?: return@mapNotNull null
                OpenImageResult(s("id") ?: return@mapNotNull null, s("title") ?: "Untitled", s("thumbnail") ?: return@mapNotNull null,
                    s("url") ?: return@mapNotNull null, license, s("source"))
            }
        }
    }

    suspend fun download(url: String): ByteArray = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", AdsbClient.USER_AGENT).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            r.body!!.bytes()
        }
    }
}
