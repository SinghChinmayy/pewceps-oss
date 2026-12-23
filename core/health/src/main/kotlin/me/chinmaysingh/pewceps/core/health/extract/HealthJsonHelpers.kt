package me.chinmaysingh.pewceps.core.health.extract

import androidx.health.connect.client.records.metadata.Metadata
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

internal fun JsonObjectBuilder.putOpt(key: String, value: String?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

internal fun JsonObjectBuilder.putOpt(key: String, value: Number?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

internal fun JsonObjectBuilder.putOpt(key: String, value: Boolean?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

internal fun JsonObjectBuilder.putInstant(key: String, instant: Instant?) {
    put(key, instant?.let { JsonPrimitive(it.toEpochMilli()) } ?: JsonNull)
}

internal fun JsonObjectBuilder.putZoneOffset(key: String, offset: ZoneOffset?) {
    put(key, offset?.let { JsonPrimitive(it.totalSeconds) } ?: JsonNull)
}

internal fun JsonObjectBuilder.putDurationMillis(key: String, duration: Duration?) {
    put(key, duration?.let { JsonPrimitive(it.toMillis()) } ?: JsonNull)
}

internal fun serializeMetadata(metadata: Metadata): JsonObject = buildJsonObject {
    put("id", JsonPrimitive(metadata.id))
    put("dataOriginPackage", JsonPrimitive(metadata.dataOrigin.packageName))
    put("lastModifiedTimeMillis", JsonPrimitive(metadata.lastModifiedTime.toEpochMilli()))
    put("recordingMethod", JsonPrimitive(metadata.recordingMethod))
    put("recordingMethodLabel", JsonPrimitive(HealthEnumLabels.recordingMethod(metadata.recordingMethod)))
    putOpt("clientRecordId", metadata.clientRecordId)
    put("clientRecordVersion", JsonPrimitive(metadata.clientRecordVersion))
    val dev = metadata.device
    put(
        "device",
        if (dev == null) {
            JsonNull
        } else {
            buildJsonObject {
                put("type", JsonPrimitive(dev.type))
                put("typeLabel", JsonPrimitive(HealthEnumLabels.deviceType(dev.type)))
                putOpt("manufacturer", dev.manufacturer)
                putOpt("model", dev.model)
            }
        },
    )
}

internal fun formatDecimal(value: Double, decimals: Int = 1): String =
    String.format(Locale.US, "%.${decimals}f", value)

internal fun formatDurationShort(duration: Duration): String {
    val totalMinutes = duration.toMinutes().coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        else -> "${minutes}m"
    }
}

internal inline fun <T> List<T>.toJsonArray(transform: (T) -> JsonElement): JsonArray =
    JsonArray(map(transform))

/** Downsamples evenly via stride when [size] exceeds [maxItems] so a single Room `payloadJson` row stays under CursorWindow limits. */
internal inline fun <T> List<T>.toBoundedJsonArray(maxItems: Int = 500, transform: (T) -> JsonElement): JsonArray {
    if (size <= maxItems || maxItems <= 0) return JsonArray(map(transform))
    val out = ArrayList<JsonElement>(maxItems)
    val step = (size - 1).toDouble() / (maxItems - 1).coerceAtLeast(1)
    var lastIdx = -1
    for (i in 0 until maxItems) {
        val idx = (i * step).toInt().coerceIn(0, size - 1)
        if (idx != lastIdx) {
            out += transform(this[idx])
            lastIdx = idx
        }
    }
    return JsonArray(out)
}
