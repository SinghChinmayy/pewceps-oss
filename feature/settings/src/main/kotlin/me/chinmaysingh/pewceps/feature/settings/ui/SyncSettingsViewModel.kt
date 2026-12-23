package me.chinmaysingh.pewceps.feature.settings.ui

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.ConnectQrParser
import me.chinmaysingh.pewceps.core.sync.ConnectQrPayload
import me.chinmaysingh.pewceps.core.sync.ConnectionMethod
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncEngine
import me.chinmaysingh.pewceps.core.sync.SyncException
import me.chinmaysingh.pewceps.core.sync.SyncSettings
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import javax.inject.Inject

enum class SyncBusy { Testing, Pairing, Syncing }

@Immutable
data class SyncUiState(
    val method: ConnectionMethod = ConnectionMethod.TAILSCALE,
    val authMode: AuthMode = AuthMode.DEVICE_TOKEN,
    val address: String = "",
    val token: String = "",
    val busy: SyncBusy? = null,
    /** The outcome of the last test, pairing or sync, shown under the buttons. */
    val message: String? = null,
    val messageIsError: Boolean = false,
) {
    val canRun: Boolean
        get() = busy == null && address.isNotBlank() && (authMode == AuthMode.TAILSCALE_IDENTITY || token.isNotBlank())
}

@HiltViewModel
class SyncSettingsViewModel @Inject constructor(
    private val settings: SyncSettingsRepository,
    private val api: SyncApi,
    private val engine: SyncEngine,
) : ViewModel() {
    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = settings.current()
            _state.update {
                it.copy(
                    method = saved.method,
                    authMode = saved.authMode,
                    address = saved.address,
                    token = saved.token,
                )
            }
        }
    }

    fun setAddress(value: String) {
        _state.update { it.copy(address = value, message = null) }
        persist()
    }

    fun setToken(value: String) {
        _state.update { it.copy(token = value, message = null) }
        persist()
    }

    fun setMethod(method: ConnectionMethod) {
        _state.update { it.copy(method = method, message = null) }
        persist()
    }

    fun setAuthMode(authMode: AuthMode) {
        _state.update { it.copy(authMode = authMode, message = null) }
        persist()
    }

    fun showError(message: String) {
        _state.update { it.copy(busy = null, message = message, messageIsError = true) }
    }

    fun onQrScanned(raw: String) {
        val payload = ConnectQrParser.parse(raw)
        if (payload == null) {
            showError("That isn't a Pewceps server QR code.")
            return
        }
        if (_state.value.busy != null) return
        _state.update {
            when (payload) {
                is ConnectQrPayload.PairCode -> it.copy(
                    method = payload.method,
                    authMode = AuthMode.DEVICE_TOKEN,
                    address = payload.address,
                    busy = SyncBusy.Pairing,
                    message = null,
                )
                is ConnectQrPayload.DirectToken -> it.copy(
                    method = payload.method,
                    authMode = AuthMode.DEVICE_TOKEN,
                    address = payload.address,
                    token = payload.token,
                    busy = SyncBusy.Testing,
                    message = null,
                )
                is ConnectQrPayload.TailscaleIdentity -> it.copy(
                    method = payload.method,
                    authMode = AuthMode.TAILSCALE_IDENTITY,
                    address = payload.address,
                    token = "",
                    busy = SyncBusy.Testing,
                    message = null,
                )
            }
        }
        viewModelScope.launch {
            val outcome = try {
                when (payload) {
                    is ConnectQrPayload.PairCode -> {
                        val deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
                        val minted = api.pair(payload.address, payload.code, deviceName)
                        _state.update { it.copy(token = minted) }
                        persistNow()
                        api.ping()
                        "Paired and connected." to false
                    }
                    is ConnectQrPayload.DirectToken -> {
                        persistNow()
                        api.ping()
                        "Connected." to false
                    }
                    is ConnectQrPayload.TailscaleIdentity -> {
                        persistNow()
                        api.ping()
                        "Connected via Tailscale identity." to false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncException) {
                (e.message ?: "Connection failed.") to true
            } catch (e: Exception) {
                "Connection failed: ${e.message ?: e::class.simpleName}" to true
            }
            _state.update { it.copy(busy = null, message = outcome.first, messageIsError = outcome.second) }
        }
    }

    private fun persist() {
        val s = _state.value
        viewModelScope.launch { settings.save(SyncSettings(s.method, s.authMode, s.address, s.token)) }
    }

    fun testConnection() = run(SyncBusy.Testing) {
        api.ping()
        if (_state.value.authMode == AuthMode.TAILSCALE_IDENTITY) "Connected via Tailscale identity." else "Connected."
    }

    fun syncNow() = run(SyncBusy.Syncing) { "Synced. ${engine.syncAll().summary}." }

    private fun run(busy: SyncBusy, block: suspend () -> String) {
        if (!_state.value.canRun) return
        _state.update { it.copy(busy = busy, message = null) }
        viewModelScope.launch {
            val result = try {
                persistNow()
                block() to false
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncException) {
                (e.message ?: "Sync failed.") to true
            } catch (e: Exception) {
                "Sync failed: ${e.message ?: e::class.simpleName}" to true
            }
            _state.update { it.copy(busy = null, message = result.first, messageIsError = result.second) }
        }
    }

    private suspend fun persistNow() {
        val s = _state.value
        settings.save(SyncSettings(s.method, s.authMode, s.address, s.token))
    }
}
