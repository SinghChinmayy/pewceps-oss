package me.chinmaysingh.pewceps.feature.health.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.health.data.DailyHealthEntity
import me.chinmaysingh.pewceps.core.health.data.HealthAvailability
import me.chinmaysingh.pewceps.core.health.data.HealthSyncMeta
import me.chinmaysingh.pewceps.core.health.model.HealthRecordCategory
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PrimaryButton
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.component.SecondaryButton
import me.chinmaysingh.pewceps.core.ui.component.SectionHeader
import me.chinmaysingh.pewceps.core.ui.component.TagChip
import me.chinmaysingh.pewceps.core.ui.component.ValueChip
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val ContentMaxWidth = 600.dp

@Composable
fun HealthScreen(
    onBack: () -> Unit,
    onOpenTypeDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HealthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val colors = MaterialTheme.colorScheme

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
        onResult = viewModel::onPermissionsResult,
    )
    val historyPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
        onResult = viewModel::onHistoryPermissionResult,
    )
    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
        onResult = viewModel::onBackgroundPermissionResult,
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshStatus()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .navigationBarsPadding(),
    ) {
        PushedTopBar(
            title = "Health Connect",
            onBack = onBack,
            scrolled = scrolled,
            actions = {
                if (state.availability == HealthAvailability.AVAILABLE && state.permissions.hasAnyRecordPermission) {
                    IconButton(
                        onClick = {
                            if (state.serverConfigured) viewModel.syncWithServer() else viewModel.fetchRecent()
                        },
                        enabled = state.busy == null,
                        modifier = Modifier.size(48.dp).semantics { contentDescription = "Sync Health Connect" },
                    ) {
                        Icon(
                            painter = painterResource(PewcepsIcons.Sync),
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            },
        )

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (!state.loaded) return@Box

            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                if (state.availability != HealthAvailability.AVAILABLE) {
                    item {
                        UnavailableCard(
                            availability = state.availability,
                            onInstallOrOpen = { context.startActivity(viewModel.providerSettingsIntent()) },
                        )
                    }
                    return@LazyColumn
                }

                if (!state.permissions.hasAnyRecordPermission && state.permissions.medicalGrantedCount == 0) {
                    item {
                        PermissionsPromptCard(
                            totalSupported = state.permissions.totalRecordTypes,
                            onConnect = { permissionLauncher.launch(viewModel.permissionsToRequest()) },
                        )
                    }
                    return@LazyColumn
                }

                item {
                    SyncControlsCard(
                        state = state,
                        onFetchRecent = viewModel::fetchRecent,
                        onFetchHistory = {
                            if (state.permissions.historySupported && !state.permissions.historyGranted) {
                                historyPermissionLauncher.launch(viewModel.historyPermissionSet())
                            } else {
                                viewModel.fetchFullHistory()
                            }
                        },
                        onSyncServer = viewModel::syncWithServer,
                        onToggleHistoric = { enabled ->
                            if (enabled && state.permissions.historySupported && !state.permissions.historyGranted) {
                                historyPermissionLauncher.launch(viewModel.historyPermissionSet())
                            } else {
                                viewModel.setHistoricFetchEnabled(enabled)
                            }
                        },
                        onToggleBackground = { enabled ->
                            if (enabled && state.permissions.backgroundSupported && !state.permissions.backgroundGranted) {
                                backgroundPermissionLauncher.launch(viewModel.backgroundPermissionSet())
                            } else {
                                viewModel.setBackgroundSyncEnabled(enabled)
                            }
                        },
                        onSelectInterval = viewModel::setSyncIntervalHours,
                        onToggleBackgroundServer = viewModel::setBackgroundServerSyncEnabled,
                        onManagePermissions = {
                            if (state.permissions.hasAllRecordPermissions &&
                                (!state.permissions.historySupported || state.permissions.historyGranted) &&
                                (!state.permissions.backgroundSupported || state.permissions.backgroundGranted)
                            ) {
                                context.startActivity(viewModel.providerSettingsIntent())
                            } else {
                                permissionLauncher.launch(viewModel.permissionsToRequest())
                            }
                        },
                    )
                }

                val latest = state.daily.firstOrNull()
                if (latest != null) {
                    item {
                        SectionHeader(title = "Latest day", meta = formatDayLabel(latest.dayIso))
                        LatestMetricsGrid(latest)
                    }
                }

                item {
                    SectionHeader(
                        title = "All Health Connect data",
                        meta = "${state.totalRecordCount} records · ${state.totalSampleCount} samples",
                    )
                    CategoryFilterBar(
                        selected = state.selectedCategory,
                        onlyWithData = state.showOnlyWithData,
                        onSelectCategory = viewModel::selectCategory,
                        onToggleOnlyWithData = viewModel::toggleOnlyWithData,
                    )
                }

                val filteredItems = state.recordTypeItems.filter { item ->
                    val catMatch = state.selectedCategory == null || item.type.category == state.selectedCategory
                    val dataMatch = !state.showOnlyWithData || item.count > 0
                    catMatch && dataMatch
                }

                if (filteredItems.isEmpty() && state.selectedCategory != HealthRecordCategory.MEDICAL) {
                    item {
                        EmptyState(
                            icon = PewcepsIcons.MonitorHeart,
                            title = "No matching parameters",
                            body = "Tap \"With data\" off or fetch Health Connect records to populate all types.",
                        )
                    }
                } else if (state.selectedCategory != HealthRecordCategory.MEDICAL) {
                    itemsIndexed(filteredItems, key = { _, it -> it.type.key }) { idx, item ->
                        RecordTypeRow(
                            item = item,
                            onClick = { onOpenTypeDetail(item.type.key) },
                        )
                        if (idx < filteredItems.lastIndex) Hairline()
                    }
                }

                if (state.permissions.medicalSupported &&
                    (state.selectedCategory == null || state.selectedCategory == HealthRecordCategory.MEDICAL) &&
                    (!state.showOnlyWithData || state.medicalResourceCount > 0)
                ) {
                    item(key = "medical_fhir_row") {
                        if (filteredItems.isNotEmpty() && state.selectedCategory != HealthRecordCategory.MEDICAL) Hairline()
                        MedicalSummaryRow(
                            grantedCount = state.permissions.medicalGrantedCount,
                            storedCount = state.medicalResourceCount,
                            onClick = { onOpenTypeDetail(MEDICAL_KEY) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnavailableCard(availability: HealthAvailability, onInstallOrOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = if (availability == HealthAvailability.UPDATE_REQUIRED) {
                    "Health Connect needs an update"
                } else {
                    "Health Connect is unavailable on this device"
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Text(
                text = if (availability == HealthAvailability.UPDATE_REQUIRED) {
                    "Update Health Connect so Pewceps can read all metrics from Google Health, wearables, and apps."
                } else {
                    "This Android build does not report an active Health Connect provider."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (availability == HealthAvailability.UPDATE_REQUIRED) {
                PrimaryButton(text = "Update Health Connect", onClick = onInstallOrOpen)
            }
        }
    }
}

@Composable
private fun PermissionsPromptCard(totalSupported: Int, onConnect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Connect Health Connect",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Text(
                text = "Read all $totalSupported Health Connect data types (activity, workouts, heart rate, HRV, SpO₂, skin temperature, sleep, nutrition, body, cycle, plus historic & background sync) into your private phone database.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            PrimaryButton(text = "Grant Health Connect access", onClick = onConnect)
        }
    }
}

@Composable
private fun SyncControlsCard(
    state: HealthUiState,
    onFetchRecent: () -> Unit,
    onFetchHistory: () -> Unit,
    onSyncServer: () -> Unit,
    onToggleHistoric: (Boolean) -> Unit,
    onToggleBackground: (Boolean) -> Unit,
    onSelectInterval: (Int) -> Unit,
    onToggleBackgroundServer: (Boolean) -> Unit,
    onManagePermissions: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extraColors = LocalPewcepsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${state.permissions.grantedRecordTypesCount} of ${state.permissions.totalRecordTypes} types granted",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                    )
                    Text(
                        text = buildString {
                            append(if (state.permissions.historyGranted) "History granted" else "30-day window")
                            append(" · ")
                            append(if (state.permissions.backgroundGranted) "Background granted" else "Foreground only")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                AccentTextButton(text = "Permissions", onClick = onManagePermissions)
            }

            if (state.lastImportAtMillis != null) {
                Text(
                    text = "Last fetch: ${formatTimestamp(state.lastImportAtMillis)}" +
                        (state.lastSyncSummary?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }

            if (state.lastHistoricSyncAtMillis != null) {
                Text(
                    text = "Last full history fetch: ${formatTimestamp(state.lastHistoricSyncAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }

            if (state.serverConfigured) {
                Text(
                    text = if (state.totalPendingServerItems > 0) {
                        "${state.totalPendingServerItems} items queued for server backup"
                    } else if (state.lastServerSyncAtMillis != null) {
                        "Server backed up ${formatTimestamp(state.lastServerSyncAtMillis)}"
                    } else {
                        "Server paired and ready"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.totalPendingServerItems > 0) extraColors.warning else extraColors.success,
                )
            }

            Hairline(inset = 0.dp)

            OptionSwitchRow(
                title = "Fetch historic data",
                subtitle = if (state.permissions.historyGranted) {
                    "Include all records older than 30 days on sync"
                } else {
                    "Request extended history access beyond 30 days"
                },
                checked = state.historicFetchEnabled && state.permissions.historyGranted,
                onCheckedChange = onToggleHistoric,
            )

            OptionSwitchRow(
                title = "Background data sync",
                subtitle = if (state.permissions.backgroundGranted) {
                    "Periodically fetch new Health Connect records in background"
                } else {
                    "Request background read permission and schedule sync"
                },
                checked = state.backgroundSyncEnabled,
                onCheckedChange = onToggleBackground,
            )

            if (state.backgroundSyncEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Background interval",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HealthSyncMeta.SUPPORTED_INTERVAL_HOURS.forEach { hours ->
                            ValueChip(
                                label = "${hours}h",
                                selected = state.syncIntervalHours == hours,
                                onClick = { onSelectInterval(hours) },
                                chipRole = Role.RadioButton,
                            )
                        }
                    }
                }
            }

            OptionSwitchRow(
                title = "Sync to server in background",
                subtitle = if (state.serverConfigured) {
                    "Automatically push fetched data to your Pewceps server"
                } else {
                    "Pair your server in Settings to enable automatic uploads"
                },
                checked = state.backgroundServerSyncEnabled,
                onCheckedChange = onToggleBackgroundServer,
            )

            if (state.busy != null) {
                val prog = state.progress
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (prog != null && prog.totalTypes > 0) {
                        LinearProgressIndicator(
                            progress = { (prog.completedTypes.toFloat() / prog.totalTypes).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.primary,
                            trackColor = colors.surfaceContainerHigh,
                        )
                        Text(
                            text = "${prog.currentLabel} (${prog.completedTypes + 1}/${prog.totalTypes}) · ${prog.recordsUpserted} fetched",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.primary,
                            trackColor = colors.surfaceContainerHigh,
                        )
                        Text(
                            text = when (state.busy) {
                                HealthBusy.Importing -> "Fetching Health Connect changes…"
                                HealthBusy.FetchingHistory -> "Fetching historic Health Connect data…"
                                HealthBusy.Syncing -> "Fetching & syncing to server…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            state.message?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.messageIsError) colors.error else extraColors.success,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    text = "Sync now",
                    onClick = onFetchRecent,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    text = "Fetch history",
                    onClick = onFetchHistory,
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.serverConfigured) {
                PrimaryButton(text = "Sync to server now", onClick = onSyncServer)
            }
        }
    }
}

@Composable
private fun OptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary,
            ),
        )
    }
}

@Composable
private fun LatestMetricsGrid(day: DailyHealthEntity) {
    val tiles = buildList {
        day.steps?.let { add("Steps" to "$it") }
        day.distanceMeters?.let { add("Distance" to String.format(Locale.US, "%.2f km", it / 1000.0)) }
        day.activeCaloriesKcal?.let { add("Active kcal" to "${it.roundToInt()} kcal") }
        day.totalCaloriesKcal?.let { add("Total kcal" to "${it.roundToInt()} kcal") }
        day.restingHrBpm?.let { add("Resting HR" to "${it.roundToInt()} bpm") }
        day.hrvRmssdMs?.let { add("HRV (RMSSD)" to String.format(Locale.US, "%.1f ms", it)) }
        day.spo2Pct?.let { add("SpO₂" to String.format(Locale.US, "%.1f%%", it)) }
        day.respiratoryRateRpm?.let { add("Resp rate" to String.format(Locale.US, "%.1f rpm", it)) }
        day.skinTempDeltaC?.let { add("Skin temp Δ" to String.format(Locale.US, "%+.2f °C", it)) }
        day.sleepDurationMin?.let { add("Sleep" to formatDuration(it)) }
        day.mindfulnessDurationMin?.let { add("Mindfulness" to formatDuration(it)) }
        day.hydrationMl?.let { add("Hydration" to "${it.roundToInt()} mL") }
        day.nutritionCaloriesKcal?.let { add("Nutrition" to "${it.roundToInt()} kcal") }
        day.weightKg?.let { add("Weight" to String.format(Locale.US, "%.1f kg", it)) }
        day.bodyFatPct?.let { add("Body fat" to String.format(Locale.US, "%.1f%%", it)) }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, value) ->
                    MetricTile(label = label, value = value, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CategoryFilterBar(
    selected: HealthRecordCategory?,
    onlyWithData: Boolean,
    onSelectCategory: (HealthRecordCategory?) -> Unit,
    onToggleOnlyWithData: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TagChip(
            label = "With data",
            selected = onlyWithData,
            onClick = onToggleOnlyWithData,
        )
        TagChip(
            label = "All",
            selected = selected == null,
            onClick = { onSelectCategory(null) },
        )
        HealthRecordCategory.entries.forEach { cat ->
            TagChip(
                label = cat.label,
                selected = selected == cat,
                onClick = { onSelectCategory(cat) },
            )
        }
    }
}

@Composable
private fun RecordTypeRow(item: RecordTypeItemUi, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val extraColors = LocalPewcepsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = item.type.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
            )
            val sub = buildString {
                append(item.type.category.label)
                append(" · ")
                append(
                    when {
                        !item.supported -> "Not supported on OS"
                        !item.permissionGranted -> "Permission needed"
                        item.latestSummary != null -> item.latestSummary
                        else -> "No records"
                    },
                )
                item.lastError?.let { append(" · $it") }
            }
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = if (item.lastError != null) colors.error else colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${item.count}",
            style = MaterialTheme.typography.titleSmall,
            color = if (item.count > 0) extraColors.success else colors.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun MedicalSummaryRow(grantedCount: Int, storedCount: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val extraColors = LocalPewcepsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Personal health records (FHIR)",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
            )
            Text(
                text = "Medical · $grantedCount/12 categories granted",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Text(
            text = "$storedCount",
            style = MaterialTheme.typography.titleSmall,
            color = if (storedCount > 0) extraColors.success else colors.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

private fun formatDayLabel(dayIso: String): String = runCatching {
    LocalDate.parse(dayIso).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
}.getOrDefault(dayIso)

private fun formatTimestamp(millis: Long): String =
    DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(millis))

private fun formatDuration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
