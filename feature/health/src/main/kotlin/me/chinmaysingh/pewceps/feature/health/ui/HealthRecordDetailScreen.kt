package me.chinmaysingh.pewceps.feature.health.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import me.chinmaysingh.pewceps.core.health.data.HealthMedicalResourceEntity
import me.chinmaysingh.pewceps.core.health.data.HealthRecordEntity
import me.chinmaysingh.pewceps.core.health.extract.HealthEnumLabels
import me.chinmaysingh.pewceps.core.health.model.HealthRecordType
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ContentMaxWidth = 600.dp
private val PrettyJson = Json { prettyPrint = true }

@Composable
fun HealthTypeDetailScreen(
    typeKey: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HealthViewModel = hiltViewModel(),
) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }

    val recordType = remember(typeKey) { HealthRecordType.fromKey(typeKey) }
    val title = if (typeKey == MEDICAL_KEY) "Medical records (FHIR)" else (recordType?.displayName ?: typeKey)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .navigationBarsPadding(),
    ) {
        PushedTopBar(title = title, onBack = onBack, scrolled = scrolled)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (typeKey == MEDICAL_KEY) {
                val resources by viewModel.observeMedicalResources().collectAsStateWithLifecycle(initialValue = emptyList())
                if (resources.isEmpty()) {
                    EmptyState(
                        icon = PewcepsIcons.MonitorHeart,
                        title = "No medical records stored",
                        body = "Grant Personal Health Record permissions and sync to fetch FHIR medical resources.",
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(resources, key = { it.id }) { res ->
                            MedicalResourceCard(res)
                        }
                    }
                }
            } else if (recordType != null) {
                val records by viewModel.observeRecords(recordType).collectAsStateWithLifecycle(initialValue = emptyList())
                if (records.isEmpty()) {
                    EmptyState(
                        icon = PewcepsIcons.MonitorHeart,
                        title = "No ${recordType.displayName.lowercase()} records yet",
                        body = "Grant permission and run Sync now or Fetch full history to import records of this type.",
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(records, key = { it.id }) { record ->
                            HealthRecordCard(record)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthRecordCard(record: HealthRecordEntity) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }

    val parsedFields = remember(expanded, record.payloadJson) {
        if (!expanded) {
            null
        } else {
            runCatching {
                val root = Json.parseToJsonElement(record.payloadJson).jsonObject
                val fields = root["fields"] as? JsonObject
                val metadata = root["metadata"] as? JsonObject
                Pair(fields, metadata)
            }.getOrNull()
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { expanded = !expanded },
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = record.primarySummary,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (expanded) "Hide fields" else "All fields",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatTimeRange(record.startTimeMillis, record.endTimeMillis),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = buildOriginLine(record),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                Hairline(inset = 0.dp)
                Spacer(Modifier.height(10.dp))
                val fields = parsedFields?.first
                if (fields != null && fields.isNotEmpty()) {
                    Text(
                        text = "Parameters",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    fields.entries.forEach { (k, v) ->
                        FieldKeyValueRow(k, formatJsonElement(v))
                    }
                }
                val meta = parsedFields?.second
                if (meta != null && meta.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Metadata",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    meta.entries.forEach { (k, v) ->
                        FieldKeyValueRow(k, formatJsonElement(v))
                    }
                }
            }
        }
    }
}

@Composable
private fun MedicalResourceCard(res: HealthMedicalResourceEntity) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(res.id) { mutableStateOf(false) }
    val prettyFhir = remember(expanded, res.fhirJson) {
        if (!expanded) {
            ""
        } else {
            runCatching {
                PrettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), Json.parseToJsonElement(res.fhirJson))
            }.getOrElse { res.fhirJson }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { expanded = !expanded },
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "${res.medicalResourceTypeLabel} · ${res.fhirResourceTypeLabel}",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${res.dataSourceName ?: res.dataSourcePackage ?: res.dataSourceId} · FHIR ${res.fhirVersion}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                Hairline(inset = 0.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = prettyFhir,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FieldKeyValueRow(key: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(0.45f).padding(end = 8.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            modifier = Modifier.weight(0.55f),
        )
    }
}

private fun buildOriginLine(record: HealthRecordEntity): String = buildString {
    append(record.dataOriginPackage)
    append(" · ")
    append(HealthEnumLabels.recordingMethod(record.recordingMethod).lowercase().replace('_', ' '))
    val deviceLabel = listOfNotNull(record.deviceManufacturer, record.deviceModel)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    if (deviceLabel.isNotBlank()) append(" · $deviceLabel")
}

private fun formatTimeRange(startMillis: Long, endMillis: Long): String {
    val fmt = DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
    val startStr = fmt.format(Instant.ofEpochMilli(startMillis))
    return if (endMillis <= startMillis) {
        startStr
    } else {
        val endFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault())
        "$startStr – ${endFmt.format(Instant.ofEpochMilli(endMillis))}"
    }
}

private fun formatJsonElement(el: kotlinx.serialization.json.JsonElement): String = when (el) {
    is JsonNull -> "—"
    is JsonPrimitive -> el.content
    is JsonArray -> "${el.size} items: " + el.take(5).joinToString(", ") { formatJsonElement(it) } +
        if (el.size > 5) " …" else ""
    is JsonObject -> el.entries.joinToString(", ") { (k, v) -> "$k=${formatJsonElement(v)}" }
}

internal const val MEDICAL_KEY = "medical"
