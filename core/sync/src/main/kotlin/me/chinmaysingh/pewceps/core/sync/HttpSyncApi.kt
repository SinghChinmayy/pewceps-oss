package me.chinmaysingh.pewceps.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import javax.inject.Inject

/** Plain `HttpURLConnection`: no extra dependency for a handful of calls. */
class HttpSyncApi @Inject constructor(
    private val settings: SyncSettingsRepository,
) : SyncApi {
    override suspend fun pair(address: String, code: String, deviceName: String): String {
        val payload = buildJsonObject {
            put("code", JsonPrimitive(code))
            put("deviceName", JsonPrimitive(deviceName))
        }
        val reply = execute(
            baseUrl = SyncSettings.normalizeBaseUrl(address),
            method = "POST",
            path = "/pair/exchange",
            bearerToken = null,
            authMode = AuthMode.DEVICE_TOKEN,
            body = payload.toString().toByteArray(),
            contentType = "application/json",
            notFoundIsNull = false,
            unauthorizedMessage = "Pairing QR expired or already used. Generate a new QR on the server.",
        )
        return Json.parseToJsonElement(String(reply!!)).jsonObject["token"]!!.jsonPrimitive.content
    }

    override suspend fun ping() {
        call("GET", "/status")
    }

    override suspend fun serverState(): ServerState? {
        val reply = call("GET", "/sync/state", notFoundIsNull = true) ?: return null
        val root = Json.parseToJsonElement(String(reply)).jsonObject
        return ServerState(root["serverId"]!!.jsonPrimitive.content, root["lastSeq"]!!.jsonPrimitive.long)
    }

    override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> {
        val body = buildJsonObject {
            put(
                "docs",
                JsonArray(
                    docs.map {
                        buildJsonObject {
                            put("id", JsonPrimitive(it.id))
                            put("updatedAt", JsonPrimitive(it.updatedAt))
                            put("deleted", JsonPrimitive(it.deleted))
                            put("data", it.data ?: JsonNull)
                        }
                    },
                ),
            )
        }
        val bytes = body.toString().toByteArray()
        val idempotencyKey = sha256Hex("PUT:/sync/docs/$collection:".toByteArray() + bytes)
        val reply = call(
            method = "PUT",
            path = "/sync/docs/$collection",
            body = bytes,
            contentType = "application/json",
            extraHeaders = mapOf("idempotency-key" to idempotencyKey),
        )
        val stale = Json.parseToJsonElement(String(reply!!)).jsonObject["stale"]?.jsonArray ?: return emptyList()
        return stale.map { parseDoc(it.jsonObject) }
    }

    private fun parseDoc(o: JsonObject) = RemoteDoc(
        id = o["id"]!!.jsonPrimitive.content,
        seq = o["seq"]!!.jsonPrimitive.long,
        updatedAt = o["updatedAt"]!!.jsonPrimitive.long,
        deleted = o["deleted"]!!.jsonPrimitive.boolean,
        data = (o["data"] as? JsonObject),
    )

    override suspend fun pullDocs(collection: String, after: Long): RemotePage {
        val root = Json.parseToJsonElement(String(call("GET", "/sync/docs/$collection?after=$after&limit=200")!!)).jsonObject
        val docs = root["docs"]!!.jsonArray.map { parseDoc(it.jsonObject) }
        return RemotePage(docs, root["nextAfter"]?.jsonPrimitive?.contentOrNull?.toLongOrNull())
    }

    override suspend fun blobIds(): Set<String> {
        val root = Json.parseToJsonElement(String(call("GET", "/sync/photos-index")!!)).jsonObject
        return root["blobs"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()
    }

    override suspend fun putBlob(id: String, bytes: ByteArray) {
        call(
            method = "PUT",
            path = "/sync/photos/$id/blob",
            body = bytes,
            contentType = "image/jpeg",
            extraHeaders = mapOf("x-content-sha256" to sha256Hex(bytes)),
        )
    }

    override suspend fun getBlob(id: String): ByteArray? = call("GET", "/sync/photos/$id/blob", notFoundIsNull = true)

    override suspend fun putHealth(payload: JsonObject): HealthSyncResult {
        val bytes = payload.toString().toByteArray()
        val idempotencyKey = sha256Hex("PUT:/sync/health:".toByteArray() + bytes)
        val reply = call(
            method = "PUT",
            path = "/sync/health",
            body = bytes,
            contentType = "application/json",
            extraHeaders = mapOf("idempotency-key" to idempotencyKey),
        )
        val applied = Json.parseToJsonElement(String(reply!!)).jsonObject["applied"]!!.jsonObject
        return HealthSyncResult(
            daily = applied["daily"]?.jsonPrimitive?.int ?: 0,
            sleep = applied["sleep"]?.jsonPrimitive?.int ?: 0,
            exercises = applied["exercises"]?.jsonPrimitive?.int ?: 0,
            samples = applied["samples"]?.jsonPrimitive?.int ?: 0,
            deletedSamples = applied["deletedSamples"]?.jsonPrimitive?.int ?: 0,
            records = applied["records"]?.jsonPrimitive?.int ?: 0,
            medicalResources = applied["medicalResources"]?.jsonPrimitive?.int ?: 0,
            deletedRecords = applied["deletedRecords"]?.jsonPrimitive?.int ?: 0,
        )
    }

    private suspend fun call(
        method: String,
        path: String,
        body: ByteArray? = null,
        contentType: String? = null,
        notFoundIsNull: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): ByteArray? {
        val s = settings.current()
        if (!s.isConfigured) {
            val msg = if (s.authMode == AuthMode.TAILSCALE_IDENTITY) {
                "Enter the server address first."
            } else {
                "Scan the server QR or enter the address and token first."
            }
            throw SyncException(msg)
        }
        val unauthorizedMessage = if (s.authMode == AuthMode.TAILSCALE_IDENTITY) {
            "Server rejected Tailscale identity. Enable it on the server and sign in to the same Tailscale account on both devices."
        } else {
            "The server rejected the token. Pair this phone again from the server page."
        }
        return execute(
            baseUrl = s.baseUrl,
            method = method,
            path = path,
            bearerToken = s.token.takeIf { s.authMode == AuthMode.DEVICE_TOKEN && it.isNotBlank() },
            authMode = s.authMode,
            body = body,
            contentType = contentType,
            notFoundIsNull = notFoundIsNull,
            unauthorizedMessage = unauthorizedMessage,
            extraHeaders = extraHeaders,
        )
    }

    private suspend fun execute(
        baseUrl: String,
        method: String,
        path: String,
        bearerToken: String?,
        authMode: AuthMode,
        body: ByteArray?,
        contentType: String?,
        notFoundIsNull: Boolean,
        unauthorizedMessage: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): ByteArray? = withContext(Dispatchers.IO) {
        val conn = try {
            (URL(baseUrl + path).openConnection() as HttpURLConnection)
        } catch (e: IOException) {
            throw SyncException("That server address isn't valid.", e)
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8_000
            conn.readTimeout = 60_000
            if (authMode == AuthMode.DEVICE_TOKEN && bearerToken != null) {
                conn.setRequestProperty("authorization", "Bearer $bearerToken")
            }
            for ((k, v) in extraHeaders) {
                conn.setRequestProperty(k, v)
            }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("content-type", contentType ?: "application/octet-stream")
                val wireBody = maybeGzip(body, contentType)
                if (wireBody !== body) {
                    conn.setRequestProperty("content-encoding", "gzip")
                }
                conn.setFixedLengthStreamingMode(wireBody.size)
                conn.outputStream.use { it.write(wireBody) }
            }
            val code = conn.responseCode
            when {
                code == 404 && notFoundIsNull -> null
                code == 401 -> throw SyncException(unauthorizedMessage)
                code !in 200..299 -> throw SyncException("Server error ($code).")
                else -> conn.inputStream.use { it.readBytes() }
            }
        } catch (e: SyncException) {
            throw e
        } catch (e: IOException) {
            throw SyncException(
                "Can't reach the server. Is Tailscale on, on this phone and on the Mac, and is the server running?",
                e,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun maybeGzip(body: ByteArray, contentType: String?): ByteArray {
        if (body.size < 4096 || contentType != "application/json") return body
        val out = ByteArrayOutputStream(body.size / 3)
        GZIPOutputStream(out).use { it.write(body) }
        val compressed = out.toByteArray()
        return if (compressed.size < body.size) compressed else body
    }
}
