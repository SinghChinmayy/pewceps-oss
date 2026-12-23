package me.chinmaysingh.pewceps.core.sync

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

sealed interface ConnectQrPayload {
    val method: ConnectionMethod
    val address: String

    data class PairCode(
        override val method: ConnectionMethod,
        override val address: String,
        val code: String,
    ) : ConnectQrPayload

    data class DirectToken(
        override val method: ConnectionMethod,
        override val address: String,
        val token: String,
    ) : ConnectQrPayload

    data class TailscaleIdentity(
        override val method: ConnectionMethod,
        override val address: String,
    ) : ConnectQrPayload
}

/** Parses `pewceps://connect?...` QR payloads produced by the Pewceps server web UI. */
object ConnectQrParser {
    fun parse(raw: String): ConnectQrPayload? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "pewceps" || uri.host != "connect") return null
        val params = parseQuery(uri.rawQuery.orEmpty())
        val address = params["address"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val method = ConnectionMethod.fromKey(params["method"])
        return when (params["auth"]) {
            "pair" -> {
                val code = params["code"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                ConnectQrPayload.PairCode(method, address, code)
            }
            "token" -> {
                val token = params["token"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                ConnectQrPayload.DirectToken(method, address, token)
            }
            "tailscale" -> ConnectQrPayload.TailscaleIdentity(method, address)
            else -> null
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in query.split('&')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val k = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8)
            val v = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8)
            out[k] = v
        }
        return out
    }
}
