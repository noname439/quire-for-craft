package com.xs.quire.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException("HTTP $code: $message") {
    /** Client errors other than rate limits mean the request itself is wrong; retrying won't help. */
    val isPermanent get() = code in 400..499 && code != 429 && code != 408
}

data class RemoteFolder(val id: String, val name: String, val parentId: String?, val documentCount: Int)
data class RemoteDoc(val id: String, val title: String, val lastModifiedAt: String?, val createdAt: String?)

/** Thin client for Craft's REST API, throttled to stay under its rate limits. */
class CraftApi(private val base: String, private val apiKey: String?) {

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private val gate = Mutex()
    private var lastCall = 0L

    private val jsonType = "application/json".toMediaType()

    private suspend fun call(configure: Request.Builder.() -> Unit): String = withContext(Dispatchers.IO) {
        var attempt = 0
        var result: String? = null
        while (result == null) {
            gate.withLock {
                // Craft allows 100 requests a minute per space; keep a margin.
                val wait = lastCall + MIN_INTERVAL_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                lastCall = System.currentTimeMillis()
            }
            val rb = Request.Builder().header("Accept", "application/json")
            apiKey?.takeIf { it.isNotBlank() }?.let { rb.header("Authorization", "Bearer $it") }
            rb.configure()
            val req = rb.build()
            var retryDelay = 0L
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                when {
                    resp.code == 429 && attempt < 6 -> {
                        attempt++
                        retryDelay = 1000L * (resp.header("Retry-After")?.toLongOrNull() ?: (5L shl attempt).coerceAtMost(60))
                    }
                    resp.code >= 500 && attempt < 2 -> {
                        attempt++
                        retryDelay = 3000L * attempt
                    }
                    !resp.isSuccessful -> throw ApiException(resp.code, body.take(300))
                    else -> result = body
                }
                Unit
            }
            if (result == null) delay(retryDelay)
        }
        result!!
    }

    private fun endpoint(path: String, vararg q: Pair<String, String?>): String {
        val b = (base.trimEnd('/') + path).toHttpUrl().newBuilder()
        q.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build().toString()
    }

    private fun parse(s: String): JsonElement = QuireJson.parseToJsonElement(s)

    private fun items(e: JsonElement): List<JsonObject> {
        val arr = when (e) {
            is JsonArray -> e
            is JsonObject -> (e["items"] ?: e["data"] ?: e["documents"]) as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { it as? JsonObject }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    // ---- Reading ----

    suspend fun connection(): JsonObject = parse(call { url(endpoint("/connection")) }).jsonObject

    suspend fun folders(): List<RemoteFolder> {
        val out = mutableListOf<RemoteFolder>()
        fun walk(list: List<JsonObject>, parent: String?) {
            for (f in list) {
                val id = f.s("id") ?: continue
                out += RemoteFolder(id, f.s("name") ?: "Untitled", parent, (f["documentCount"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0)
                (f["folders"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.let { walk(it, id) }
            }
        }
        walk(items(parse(call { url(endpoint("/folders")) })), null)
        return out
    }

    suspend fun documents(location: String? = null, folderId: String? = null): List<RemoteDoc> {
        val s = call { url(endpoint("/documents", "location" to location, "folderId" to folderId, "fetchMetadata" to "true")) }
        return items(parse(s)).mapNotNull { o ->
            val id = o.s("id") ?: return@mapNotNull null
            RemoteDoc(id, o.s("title") ?: "Untitled", o.s("lastModifiedAt"), o.s("createdAt"))
        }
    }

    /** Full block tree of a document (or any page block). */
    suspend fun blocks(id: String): Node {
        val e = parse(call { url(endpoint("/blocks", "id" to id)) })
        val root: JsonObject = when (e) {
            is JsonObject -> when {
                e["id"] != null -> e
                e["data"] is JsonArray -> e["data"]!!.jsonArray.first().jsonObject
                e["items"] is JsonArray -> e["items"]!!.jsonArray.first().jsonObject
                else -> e
            }
            is JsonArray -> e.first().jsonObject
            else -> throw IOException("Unexpected blocks response")
        }
        return Node.fromJson(root)
    }

    suspend fun download(fileUrl: String, dest: File) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(fileUrl).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "download failed")
            val tmp = File(dest.path + ".part")
            resp.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(dest)
        }
    }

    // ---- Writing ----

    private fun position(pos: JsonObject): JsonObject = pos

    /** Inserts blocks; returns the new block ids in order. */
    suspend fun insertBlocks(blocks: List<JsonObject>, position: JsonObject): List<String> {
        val body = buildJsonObject {
            put("blocks", JsonArray(blocks))
            put("position", position(position))
        }
        val s = call { url(endpoint("/blocks")).post(body.toString().toRequestBody(jsonType)) }
        return items(parse(s)).mapNotNull { it.s("id") }
    }

    suspend fun updateBlocks(blocks: List<JsonObject>) {
        val body = buildJsonObject { put("blocks", JsonArray(blocks)) }
        call { url(endpoint("/blocks")).put(body.toString().toRequestBody(jsonType)) }
    }

    /** Permanently deletes blocks. Only ever called for blocks the user deleted in this app. */
    suspend fun deleteBlocks(ids: List<String>) {
        val body = buildJsonObject { put("blockIds", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }
        call { url(endpoint("/blocks")).delete(body.toString().toRequestBody(jsonType)) }
    }

    /** Uploads a file as a new block. Returns (blockId, assetUrl). */
    suspend fun upload(file: File, mime: String, position: JsonObject): Pair<String, String?> {
        val q = mutableListOf<Pair<String, String?>>()
        position.forEach { (k, v) -> q += k to (v as? JsonPrimitive)?.contentOrNull }
        q += "fileName" to file.name
        val body: RequestBody = file.readBytes().toRequestBody(mime.toMediaType())
        val s = call {
            url(endpoint("/upload", *q.toTypedArray())).post(body).header("Content-Type", mime)
        }
        val o = parse(s).jsonObject
        val id = o.s("blockId") ?: items(o).firstOrNull()?.s("id") ?: throw IOException("Upload returned no block id")
        return id to o.s("assetUrl")
    }

    /** Creates a document. Returns its id. */
    suspend fun createDocument(title: String, folderId: String?): String {
        val body = buildJsonObject {
            put("documents", buildJsonArray { add(buildJsonObject { put("title", title) }) })
            if (folderId != null) put("destination", buildJsonObject { put("folderId", folderId) })
            else put("destination", buildJsonObject { put("destination", "unsorted") })
        }
        val s = call { url(endpoint("/documents")).post(body.toString().toRequestBody(jsonType)) }
        return items(parse(s)).firstOrNull()?.s("id") ?: throw IOException("Create document returned no id")
    }

    companion object {
        const val MIN_INTERVAL_MS = 700L
    }
}
