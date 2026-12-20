package dev.efah.nextbox.ui

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val transportNames = mapOf("ws" to "WS", "grpc" to "gRPC", "http" to "HTTP", "httpupgrade" to "HTTPUpgrade", "quic" to "QUIC", "xhttp" to "XHTTP")

// protocols whose own design encrypts (TLS or QUIC): their TLS is not written
private val ownTls = setOf("hysteria", "hysteria2", "tuic", "anytls", "naive", "shadowtls", "juicity", "trusttunnel", "masque-client")

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.on(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

/**
 * The transport and encryption of a node beyond its protocol's defaults,
 * e.g. "WS · TLS", "Reality", "gRPC · TLS"; "" for plain TCP. Shared with
 * NextBox for Windows (transportLabel in frontend/src/util.ts).
 */
fun transportLabel(type: String, ob: JsonObject): String {
    val parts = mutableListOf<String>()
    (ob.obj("transport")?.get("type") as? JsonPrimitive)?.content?.let { parts += transportNames[it] ?: it }
    if (ob.containsKey("shadowtls")) parts += "ShadowTLS"
    ob.obj("tls")?.let { tls ->
        if (tls.on("enabled")) {
            when {
                tls.obj("reality")?.on("enabled") == true -> parts += "Reality"
                type !in ownTls -> parts += "TLS"
            }
        }
    }
    if (ob.containsKey("nextbox_via")) parts += T("中转")
    return parts.joinToString(" · ")
}
