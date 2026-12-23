package me.chinmaysingh.pewceps.core.sync

import kotlinx.coroutines.flow.Flow

/** How the phone reaches the server. Tailscale is the only way for now; more get added here. */
enum class ConnectionMethod(val key: String, val label: String) {
    TAILSCALE("tailscale", "Tailscale"),
    ;

    companion object {
        fun fromKey(key: String?): ConnectionMethod = entries.firstOrNull { it.key == key } ?: TAILSCALE
    }
}

/** How the phone authenticates against the server. */
enum class AuthMode(val key: String, val label: String) {
    DEVICE_TOKEN("token", "Device token"),
    TAILSCALE_IDENTITY("tailscale", "Tailscale identity"),
    ;

    companion object {
        fun fromKey(key: String?): AuthMode = entries.firstOrNull { it.key == key } ?: DEVICE_TOKEN
    }
}

data class SyncSettings(
    val method: ConnectionMethod = ConnectionMethod.TAILSCALE,
    val authMode: AuthMode = AuthMode.DEVICE_TOKEN,
    /** What the person typed or scanned: `mac.tail1234.ts.net:8787`, or a full `https://...` URL. */
    val address: String = "",
    val token: String = "",
) {
    val isConfigured: Boolean
        get() = address.isNotBlank() && (authMode == AuthMode.TAILSCALE_IDENTITY || token.isNotBlank())

    /** `http://` is assumed when no scheme is typed: Tailscale already encrypts the link. */
    val baseUrl: String get() = normalizeBaseUrl(address)

    companion object {
        fun normalizeBaseUrl(address: String): String {
            val a = address.trim().trimEnd('/')
            return if (a.startsWith("http://") || a.startsWith("https://")) a else "http://$a"
        }
    }
}

interface SyncSettingsRepository {
    val settings: Flow<SyncSettings>

    suspend fun current(): SyncSettings

    suspend fun save(settings: SyncSettings)
}
