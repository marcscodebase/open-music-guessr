package com.openmusicguessr.app.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.feature.history.HistoryScreen
import com.openmusicguessr.app.feature.home.HomeScreen
import com.openmusicguessr.app.feature.onboarding.OnboardingScreen
import com.openmusicguessr.app.feature.player.PlayerScreen
import com.openmusicguessr.app.feature.scanner.ScannerMode
import com.openmusicguessr.app.feature.scanner.ScannerScreen
import com.openmusicguessr.app.feature.settings.AboutScreen
import com.openmusicguessr.app.feature.settings.DatabaseSettingsScreen
import com.openmusicguessr.app.feature.settings.EditionCheckScreen
import com.openmusicguessr.app.feature.settings.GameplaySettingsScreen
import com.openmusicguessr.app.feature.settings.JellyfinConfigScreen
import com.openmusicguessr.app.feature.settings.LocalMusicConfigScreen
import com.openmusicguessr.app.feature.settings.MusicSourcesScreen
import com.openmusicguessr.app.feature.settings.NavidromeConfigScreen
import com.openmusicguessr.app.feature.settings.OfflineDownloadsScreen
import com.openmusicguessr.app.feature.settings.SettingsScreen
import com.openmusicguessr.app.feature.settings.WireGuardScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AppStartupViewModel @Inject constructor(
    userPreferencesStore: UserPreferencesStore,
) : ViewModel() {
    val preferences: StateFlow<UserPreferences?> = userPreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun AppNavGraph(
    viewModel: AppStartupViewModel = hiltViewModel(),
    navController: NavHostController = rememberNavController(),
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val current = preferences ?: run {
        SplashScreen()
        return
    }

    val startDestination = remember {
        if (!current.onboardingCompleted) OnboardingRoute else HomeRoute
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable<OnboardingRoute> {
            OnboardingScreen(
                onFinished = {
                    navController.navigate(HomeRoute) {
                        popUpTo(OnboardingRoute) { inclusive = true }
                    }
                },
                onConfigureSource = { sourceId ->
                    when (sourceId) {
                        "jellyfin" -> navController.navigate(JellyfinConfigRoute)
                        "navidrome" -> navController.navigate(NavidromeConfigRoute)
                        "local" -> navController.navigate(LocalMusicConfigRoute)
                    }
                },
                onOpenWireGuard = { navController.navigate(WireGuardRoute) },
            )
        }

        composable<HomeRoute> {
            var autoOpenedScanner by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (current.launchDirectlyToScanner && !autoOpenedScanner) {
                    autoOpenedScanner = true
                    navController.navigate(ScannerRoute()) { launchSingleTop = true }
                }
            }
            HomeScreen(
                onScan = { navController.navigate(ScannerRoute()) },
                onSettings = { navController.navigate(SettingsRoute) },
                onHistory = { navController.navigate(HistoryRoute) },
                onEditionCheck = { navController.navigate(EditionCheckRoute) },
                onMusicSources = { navController.navigate(MusicSourcesRoute) },
                onWireGuard = { navController.navigate(WireGuardRoute) },
            )
        }

        composable<ScannerRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ScannerRoute>()
            ScannerScreen(
                mode = ScannerMode.fromName(route.mode),
                onBack = { navController.popBackStack() },
                onCardScanned = { rawQr, sku, cardNumber, openCandidates ->
                    navController.navigate(
                        PlayerRoute(
                            rawQr = rawQr,
                            sku = sku,
                            cardNumber = cardNumber,
                            openCandidates = openCandidates,
                        ),
                    ) {
                        launchSingleTop = true
                    }
                },
                onWireGuardImported = { configText ->
                    navController.previousBackStackEntry?.savedStateHandle
                        ?.set(WIREGUARD_QR_RESULT, configText)
                    navController.popBackStack()
                },
                onOpenSources = { navController.navigate(MusicSourcesRoute) },
                onOpenWireGuard = { navController.navigate(WireGuardRoute) },
            )
        }

        composable<PlayerRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<PlayerRoute>()
            PlayerScreen(
                rawQr = route.rawQr,
                initialSku = route.sku,
                initialCardNumber = route.cardNumber,
                openCandidates = route.openCandidates,
                onBack = { navController.popBackStack() },
                onNextCard = {
                    val popped = navController.popBackStack(ScannerRoute(), inclusive = false)
                    if (!popped) {
                        navController.navigate(ScannerRoute()) {
                            popUpTo(HomeRoute)
                        }
                    }
                },
                onOpenSources = { navController.navigate(MusicSourcesRoute) },
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onMusicSources = { navController.navigate(MusicSourcesRoute) },
                onOfflineDownloads = { navController.navigate(OfflineDownloadsRoute) },
                onEditionCheck = { navController.navigate(EditionCheckRoute) },
                onWireGuard = { navController.navigate(WireGuardRoute) },
                onDatabase = { navController.navigate(DatabaseSettingsRoute) },
                onGameplay = { navController.navigate(GameplaySettingsRoute) },
                onAbout = { navController.navigate(AboutRoute) },
            )
        }

        composable<MusicSourcesRoute> {
            MusicSourcesScreen(
                onBack = { navController.popBackStack() },
                onConfigureLocal = { navController.navigate(LocalMusicConfigRoute) },
                onConfigureJellyfin = { navController.navigate(JellyfinConfigRoute) },
                onConfigureNavidrome = { navController.navigate(NavidromeConfigRoute) },
            )
        }

        composable<JellyfinConfigRoute> {
            JellyfinConfigScreen(onBack = { navController.popBackStack() })
        }

        composable<NavidromeConfigRoute> {
            NavidromeConfigScreen(onBack = { navController.popBackStack() })
        }

        composable<LocalMusicConfigRoute> {
            LocalMusicConfigScreen(onBack = { navController.popBackStack() })
        }

        composable<OfflineDownloadsRoute> {
            OfflineDownloadsScreen(
                onBack = { navController.popBackStack() },
                onConfigureJellyfin = { navController.navigate(JellyfinConfigRoute) },
            )
        }

        composable<EditionCheckRoute> {
            EditionCheckScreen(onBack = { navController.popBackStack() })
        }

        composable<WireGuardRoute> { backStackEntry ->
            val imported = backStackEntry.savedStateHandle.get<String>(WIREGUARD_QR_RESULT)
            WireGuardScreen(
                qrConfig = imported,
                onQrConsumed = { backStackEntry.savedStateHandle.remove<String>(WIREGUARD_QR_RESULT) },
                onBack = { navController.popBackStack() },
                onScanQr = { navController.navigate(ScannerRoute(mode = ScannerMode.WIREGUARD_QR.name)) },
            )
        }

        composable<DatabaseSettingsRoute> {
            DatabaseSettingsScreen(onBack = { navController.popBackStack() })
        }

        composable<GameplaySettingsRoute> {
            GameplaySettingsScreen(onBack = { navController.popBackStack() })
        }

        composable<AboutRoute> {
            AboutScreen(onBack = { navController.popBackStack() })
        }

        composable<HistoryRoute> {
            HistoryScreen(onBack = { navController.popBackStack() })
        }
    }
}

@Composable
private fun SplashScreen() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
    }
}

const val WIREGUARD_QR_RESULT = "wireguard_qr_config"
