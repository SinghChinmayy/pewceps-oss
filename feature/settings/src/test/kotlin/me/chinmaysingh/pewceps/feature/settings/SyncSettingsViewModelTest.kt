package me.chinmaysingh.pewceps.feature.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.chinmaysingh.pewceps.core.sync.AuthMode
import me.chinmaysingh.pewceps.core.sync.CollectionState
import me.chinmaysingh.pewceps.core.sync.DocUpload
import me.chinmaysingh.pewceps.core.sync.HealthSyncResult
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.RemotePage
import me.chinmaysingh.pewceps.core.sync.SyncApi
import me.chinmaysingh.pewceps.core.sync.SyncEngine
import me.chinmaysingh.pewceps.core.sync.SyncException
import me.chinmaysingh.pewceps.core.sync.SyncSettings
import me.chinmaysingh.pewceps.core.sync.SyncSettingsRepository
import me.chinmaysingh.pewceps.core.sync.SyncStateStore
import me.chinmaysingh.pewceps.feature.settings.ui.SyncSettingsViewModel
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeSyncSettingsRepository : SyncSettingsRepository {
    private val flow = MutableStateFlow(SyncSettings())
    override val settings: Flow<SyncSettings> = flow
    override suspend fun current() = flow.value
    override suspend fun save(settings: SyncSettings) { flow.value = settings }
}

private class FakeSyncApi : SyncApi {
    var pairedAddress: String? = null
    var pairedCode: String? = null
    var mintedToken: String = "minted-device-token"
    var pairError: SyncException? = null
    var pingError: SyncException? = null
    var pingCount: Int = 0

    override suspend fun pair(address: String, code: String, deviceName: String): String {
        pairError?.let { throw it }
        pairedAddress = address
        pairedCode = code
        return mintedToken
    }

    override suspend fun ping() {
        pingError?.let { throw it }
        pingCount++
    }

    override suspend fun putDocs(collection: String, docs: List<DocUpload>): List<RemoteDoc> = emptyList()
    override suspend fun pullDocs(collection: String, after: Long) = RemotePage(emptyList(), null)
    override suspend fun blobIds(): Set<String> = emptySet()
    override suspend fun putBlob(id: String, bytes: ByteArray) = Unit
    override suspend fun getBlob(id: String): ByteArray? = null
    override suspend fun putHealth(payload: JsonObject) = HealthSyncResult(0, 0, 0, 0, 0)
}

private class FakeSyncStateStore : SyncStateStore {
    override suspend fun load(collection: String) = CollectionState()
    override suspend fun save(collection: String, state: CollectionState) = Unit
    override suspend fun serverId(): String? = null
    override suspend fun saveServerId(id: String) = Unit
    override suspend fun clear() = Unit
}

class SyncSettingsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun vm(
        repo: FakeSyncSettingsRepository = FakeSyncSettingsRepository(),
        api: FakeSyncApi = FakeSyncApi(),
    ) = SyncSettingsViewModel(repo, api, SyncEngine(emptySet(), api, FakeSyncStateStore(), Clock.systemUTC()))

    @Test
    fun `pairing QR exchanges code for device token, saves settings, and pings`() = runTest {
        val repo = FakeSyncSettingsRepository()
        val api = FakeSyncApi()
        val vm = vm(repo, api)

        vm.onQrScanned("pewceps://connect?v=1&method=tailscale&auth=pair&address=mac.tail1234.ts.net%3A8787&code=one-time-code")
        advanceUntilIdle()

        assertEquals("mac.tail1234.ts.net:8787", api.pairedAddress)
        assertEquals("one-time-code", api.pairedCode)
        assertEquals(1, api.pingCount)
        assertEquals(AuthMode.DEVICE_TOKEN, repo.current().authMode)
        assertEquals("minted-device-token", repo.current().token)
        assertEquals("Paired and connected.", vm.state.value.message)
        assertFalse(vm.state.value.messageIsError)
    }

    @Test
    fun `tailscale identity QR switches mode without token and allows running without token`() = runTest {
        val repo = FakeSyncSettingsRepository()
        val api = FakeSyncApi()
        val vm = vm(repo, api)

        vm.onQrScanned("pewceps://connect?v=1&method=tailscale&auth=tailscale&address=mac.tail1234.ts.net%3A8787")
        advanceUntilIdle()

        assertEquals(AuthMode.TAILSCALE_IDENTITY, repo.current().authMode)
        assertEquals("", repo.current().token)
        assertTrue(vm.state.value.canRun)
        assertEquals("Connected via Tailscale identity.", vm.state.value.message)
        assertFalse(vm.state.value.messageIsError)
    }

    @Test
    fun `invalid QR reports an error without modifying saved settings`() = runTest {
        val repo = FakeSyncSettingsRepository()
        val vm = vm(repo)

        vm.onQrScanned("https://not-pewceps.example")
        advanceUntilIdle()

        assertEquals("", repo.current().address)
        assertEquals("That isn't a Pewceps server QR code.", vm.state.value.message)
        assertTrue(vm.state.value.messageIsError)
    }
}
