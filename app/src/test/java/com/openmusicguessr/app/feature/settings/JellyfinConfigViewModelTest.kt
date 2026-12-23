package com.openmusicguessr.app.feature.settings

import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.JellyfinAuthMode
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.core.source.jellyfin.JellyfinQuickConnectDisabledException
import com.openmusicguessr.app.core.source.jellyfin.JellyfinQuickConnectRequest
import com.openmusicguessr.app.core.source.jellyfin.JellyfinSession
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class JellyfinConfigViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val source = mockk<JellyfinMusicSource>(relaxed = true)
    private val sourceConfigStore = mockk<SourceConfigStore>(relaxed = true)
    private val userPreferencesStore = mockk<UserPreferencesStore>(relaxed = true)

    private val resolvedUrl = "http://10.0.0.5:8096"

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { sourceConfigStore.getJellyfinConfig() } returns JellyfinConfig()
        coEvery { sourceConfigStore.getJellyfinAccessToken() } returns null
        coEvery { sourceConfigStore.getJellyfinApiKey() } returns null
        coEvery { source.resolveServerUrl(any()) } returns Result.success(resolvedUrl)
        coEvery { source.listScopeFilters() } returns Result.success(emptyList())
        coEvery { source.testConnection() } returns ConnectionTestResult.Success("Home Jellyfin", 12)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.createConfiguredViewModel(): JellyfinConfigViewModel {
        val viewModel = JellyfinConfigViewModel(source, sourceConfigStore, userPreferencesStore)
        // Let the init block finish before editing, otherwise it overwrites the fields.
        advanceUntilIdle()
        viewModel.onServerUrlChange("10.0.0.5:8096")
        viewModel.onAuthModeChange(JellyfinAuthMode.QUICK_CONNECT)
        return viewModel
    }

    private fun stubPairing() {
        coEvery { source.initiateQuickConnect(any(), any()) } returns
            Result.success(JellyfinQuickConnectRequest(secret = "qc-secret", code = "123456"))
    }

    @Test
    fun `quick connect happy path shows code and signs in after approval`() = runTest(dispatcher) {
        stubPairing()
        coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(false)
        coEvery { source.authenticateWithQuickConnect(any(), any(), any()) } returns
            Result.success(JellyfinSession(accessToken = "tok", userId = "user1", userName = "marc"))

        val viewModel = createConfiguredViewModel()

        viewModel.startQuickConnect()
        runCurrent()

        assertEquals("123456", viewModel.uiState.value.quickConnectCode)
        assertTrue(viewModel.uiState.value.quickConnectWaiting)
        assertEquals(resolvedUrl, viewModel.uiState.value.serverUrl)

        coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(true)
        advanceTimeBy(2.seconds + 1.seconds)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.signedIn)
        assertNull(viewModel.uiState.value.quickConnectCode)
        assertFalse(viewModel.uiState.value.quickConnectWaiting)
        assertEquals("marc", viewModel.uiState.value.username)
        coVerify(exactly = 1) {
            source.authenticateWithQuickConnect(resolvedUrl, "qc-secret", any())
        }
    }

    @Test
    fun `cancel stops polling without signing in`() = runTest(dispatcher) {
        stubPairing()
        coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(false)

        val viewModel = createConfiguredViewModel()
        viewModel.startQuickConnect()
        runCurrent()
        assertEquals("123456", viewModel.uiState.value.quickConnectCode)

        viewModel.cancelQuickConnect()
        runCurrent()
        advanceTimeBy(30.seconds)

        assertNull(viewModel.uiState.value.quickConnectCode)
        assertFalse(viewModel.uiState.value.quickConnectWaiting)
        assertFalse(viewModel.uiState.value.signedIn)
        coVerify(exactly = 0) { source.pollQuickConnect(any(), any(), any()) }
    }

    @Test
    fun `pending pairing expires after the timeout`() = runTest(dispatcher) {
        stubPairing()
        coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(false)

        val viewModel = createConfiguredViewModel()
        viewModel.startQuickConnect()
        runCurrent()

        advanceTimeBy(5.minutes + 1.seconds)
        runCurrent()

        assertEquals(JellyfinConfigError.QUICK_CONNECT_EXPIRED, viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.quickConnectCode)
        assertFalse(viewModel.uiState.value.quickConnectWaiting)
        assertFalse(viewModel.uiState.value.signedIn)
    }

    @Test
    fun `repeated poll failures surface a connection error`() = runTest(dispatcher) {
        stubPairing()
        coEvery { source.pollQuickConnect(any(), any(), any()) } returns
            Result.failure(IOException("network down"))

        val viewModel = createConfiguredViewModel()
        viewModel.startQuickConnect()
        runCurrent()

        advanceTimeBy(10.seconds + 1.seconds)
        runCurrent()

        assertEquals(JellyfinConfigError.CONNECTION_FAILED, viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.quickConnectCode)
        assertFalse(viewModel.uiState.value.quickConnectWaiting)
    }

    @Test
    fun `disabled quick connect is reported explicitly`() = runTest(dispatcher) {
        coEvery { source.initiateQuickConnect(any(), any()) } returns
            Result.failure(JellyfinQuickConnectDisabledException())

        val viewModel = createConfiguredViewModel()
        viewModel.startQuickConnect()
        runCurrent()

        assertEquals(JellyfinConfigError.QUICK_CONNECT_DISABLED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.busy)
        assertNull(viewModel.uiState.value.quickConnectCode)
    }

    @Test
    fun `save in quick connect mode starts pairing instead of password login`() = runTest(dispatcher) {
        stubPairing()
        coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(false)

        val viewModel = createConfiguredViewModel()

        viewModel.saveOrAuthenticate()
        runCurrent()

        coVerify(exactly = 0) { source.signInWithPassword(any(), any(), any(), any()) }
        assertEquals("123456", viewModel.uiState.value.quickConnectCode)
    }

    @Test
    fun `password login without credentials keeps the credentials error`() = runTest(dispatcher) {
        val viewModel = JellyfinConfigViewModel(source, sourceConfigStore, userPreferencesStore)
        advanceUntilIdle()
        viewModel.onServerUrlChange("10.0.0.5:8096")

        viewModel.saveOrAuthenticate()
        runCurrent()

        assertEquals(JellyfinConfigError.CREDENTIALS_REQUIRED, viewModel.uiState.value.error)
        coVerify(exactly = 0) { source.signInWithPassword(any(), any(), any(), any()) }
    }

    @Test
    fun `saving while signed in keeps the previous http scheme when the server is offline`() =
        runTest(dispatcher) {
            val stored = JellyfinConfig(
                serverUrl = "http://10.0.0.5:8096",
                username = "marc",
                userId = "user1",
                deviceId = "device-1",
            )
            coEvery { sourceConfigStore.getJellyfinConfig() } returns stored
            coEvery { sourceConfigStore.getJellyfinAccessToken() } returns "token-abc"
            coEvery { source.resolveServerUrl(any()) } returns Result.failure(IOException("offline"))

            val viewModel = JellyfinConfigViewModel(source, sourceConfigStore, userPreferencesStore)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.signedIn)

            viewModel.onServerUrlChange("10.0.0.5:8096")
            viewModel.saveOrAuthenticate()
            advanceUntilIdle()

            val saved = slot<JellyfinConfig>()
            coVerify { sourceConfigStore.saveJellyfinConfig(capture(saved)) }
            assertEquals("http://10.0.0.5:8096", saved.captured.serverUrl)
            assertTrue(viewModel.uiState.value.saved)
        }

    @Test
    fun `saving while signed in stores the resolved reachable url`() = runTest(dispatcher) {
        val stored = JellyfinConfig(
            serverUrl = "http://10.0.0.5:8096",
            username = "marc",
            userId = "user1",
            deviceId = "device-1",
        )
        coEvery { sourceConfigStore.getJellyfinConfig() } returns stored
        coEvery { sourceConfigStore.getJellyfinAccessToken() } returns "token-abc"
        coEvery { source.resolveServerUrl(any()) } returns
            Result.success("https://media.example.com")

        val viewModel = JellyfinConfigViewModel(source, sourceConfigStore, userPreferencesStore)
        advanceUntilIdle()

        viewModel.onServerUrlChange("media.example.com")
        viewModel.saveOrAuthenticate()
        advanceUntilIdle()

        val saved = slot<JellyfinConfig>()
        coVerify { sourceConfigStore.saveJellyfinConfig(capture(saved)) }
        assertEquals("https://media.example.com", saved.captured.serverUrl)
    }

    @Test
    fun `failing credential store after quick connect approval does not crash`() =
        runTest(dispatcher) {
            stubPairing()
            coEvery { source.pollQuickConnect(any(), any(), any()) } returns Result.success(true)
            coEvery { source.authenticateWithQuickConnect(any(), any(), any()) } returns
                Result.success(JellyfinSession(accessToken = "tok", userId = "user1", userName = "marc"))
            coEvery { sourceConfigStore.setJellyfinAccessToken(any()) } throws
                IllegalStateException("keystore broken")

            val viewModel = createConfiguredViewModel()
            viewModel.startQuickConnect()
            runCurrent()
            advanceTimeBy(2.seconds + 1.seconds)
            advanceUntilIdle()

            assertEquals(JellyfinConfigError.QUICK_CONNECT_FAILED, viewModel.uiState.value.error)
            assertFalse(viewModel.uiState.value.signedIn)
            assertFalse(viewModel.uiState.value.quickConnectWaiting)
        }
}
