package me.chinmaysingh.pewceps

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.navigation.PewcepsNavHost
import me.chinmaysingh.pewceps.navigation.SharedImport
import java.io.File

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val pendingSharedImport = MutableStateFlow<SharedImport?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            val sharedImport by pendingSharedImport.collectAsStateWithLifecycle()
            PewcepsTheme {
                PewcepsNavHost(
                    sharedImport = sharedImport,
                    onConsumeSharedImport = { pendingSharedImport.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val uri = extractImportUri(intent) ?: return
        lifecycleScope.launch {
            val staged = withContext(Dispatchers.IO) { stageSharedUri(uri) } ?: return@launch
            pendingSharedImport.value = staged
        }
    }

    private fun extractImportUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
    }

    /** Copies a temporary shared `content://` stream into `cacheDir` so URI permission outlives the intent. */
    private fun stageSharedUri(uri: Uri): SharedImport? = runCatching {
        val dir = File(cacheDir, "shared_imports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - STALE_CACHE_MS
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }

        val displayName = resolveDisplayName(uri)
        val safeName = displayName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .ifBlank { "shared_import.csv" }
        val target = File(dir, "${System.currentTimeMillis()}_$safeName")
        contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: return null

        SharedImport(
            fileName = displayName,
            uriString = Uri.fromFile(target).toString(),
        )
    }.getOrNull()

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }?.takeIf { it.isNotBlank() } ?: "shared_import.csv"
        }
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "shared_import.csv"
    }

    private companion object {
        const val STALE_CACHE_MS = 3_600_000L
    }
}
