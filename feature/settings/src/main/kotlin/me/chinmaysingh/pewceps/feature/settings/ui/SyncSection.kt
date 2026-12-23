package me.chinmaysingh.pewceps.feature.settings.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.ConnectionMethod
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors

/**
 * Your own server: where it is and how to reach it. Measurements and progress photos sync there.
 * Tailscale is the only connection for now; the picker is here so others slot in later.
 */
@Composable
internal fun SyncSection(viewModel: SyncSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val extraColors = LocalPewcepsColors.current
    val context = LocalContext.current
    var showScanner by rememberSaveable { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            showScanner = true
        } else {
            viewModel.showError("Camera permission is needed to scan the server QR code.")
        }
    }

    SectionHeader("Server sync")
    Caption("Back up measurements and progress photos to your own server.")
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    if (granted) showScanner = true else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                },
                enabled = state.busy == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(painterResource(PewcepsIcons.QrCodeScanner), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scan server QR")
            }

            Column {
                Label("Connection")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = "Connection method" }) {
                    ConnectionMethod.entries.forEachIndexed { index, method ->
                        SegmentedButton(
                            selected = state.method == method,
                            onClick = { viewModel.setMethod(method) },
                            shape = SegmentedButtonDefaults.itemShape(index, ConnectionMethod.entries.size),
                            modifier = Modifier.heightIn(min = 48.dp),
                            icon = {},
                            label = { Text(method.label) },
                        )
                    }
                }
                Text(
                    text = "More ways to connect will be added later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Column {
                Label("Authentication")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = "Authentication method" }) {
                    AuthMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = state.authMode == mode,
                            onClick = { viewModel.setAuthMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, AuthMode.entries.size),
                            modifier = Modifier.heightIn(min = 48.dp),
                            icon = {},
                            label = { Text(mode.label) },
                        )
                    }
                }
                if (state.authMode == AuthMode.TAILSCALE_IDENTITY) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(PewcepsIcons.Warning),
                            contentDescription = null,
                            tint = extraColors.warning,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp),
                        )
                        Text(
                            text = "Disclaimer: Tailscale identity skips tokens by trusting devices signed into your Tailscale account. Only works over Tailscale—future connection methods (LAN, tunnel) will require device token pairing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extraColors.warning,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.address,
                onValueChange = viewModel::setAddress,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Server address") },
                placeholder = { Text("mac.tailnet.ts.net:8787") },
                supportingText = { Text("Filled automatically by QR, or shown on the server page.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = if (state.authMode == AuthMode.DEVICE_TOKEN) ImeAction.Next else ImeAction.Done),
            )
            if (state.authMode == AuthMode.DEVICE_TOKEN) {
                OutlinedTextField(
                    value = state.token,
                    onValueChange = viewModel::setToken,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Device token") },
                    supportingText = { Text("Filled automatically when you scan a pairing QR.") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = viewModel::testConnection,
                    enabled = state.canRun,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Test connection") }
                Button(
                    onClick = viewModel::syncNow,
                    enabled = state.canRun,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Sync now") }
            }
            if (state.busy != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = when (state.busy) {
                            SyncBusy.Pairing -> "Pairing..."
                            SyncBusy.Testing -> "Checking..."
                            SyncBusy.Syncing -> "Syncing..."
                            null -> ""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            state.message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.messageIsError) colors.error else extraColors.success,
                )
            }
        }
    }

    if (showScanner) {
        QrScannerDialog(
            onScanned = { raw ->
                showScanner = false
                viewModel.onQrScanned(raw)
            },
            onCameraUnavailable = { msg -> viewModel.showError(msg) },
            onDismiss = { showScanner = false },
        )
    }
}
