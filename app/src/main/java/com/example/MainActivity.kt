package com.example

import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.HiddenWebViewHost
import com.example.ui.components.handleWebViewCommand
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LiveRangesScreen
import com.example.ui.screens.OtpHistorySettingsScreen
import com.example.ui.screens.WebWorkspaceScreen
import com.example.ui.state.AppDestination
import com.example.ui.theme.RCHubTheme
import com.example.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RCHubTheme {
                RCHubApp()
            }
        }
    }
}

@Composable
fun RCHubApp(viewModel: MainViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val webViewPool = remember { mutableStateMapOf<Int, WebView>() }

    DisposableEffect(Unit) {
        onDispose {
            webViewPool.values.forEach { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.destroy()
            }
            webViewPool.clear()
        }
    }

    LaunchedEffect(viewModel.webCommands) {
        viewModel.webCommands.collect { cmd ->
            handleWebViewCommand(cmd, webViewPool, clipboard, viewModel::showSnackbar)
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val navItems = listOf(
        Triple(AppDestination.HOME, stringResource(R.string.nav_home), Pair(Icons.Filled.Home, Icons.Outlined.Home)),
        Triple(AppDestination.RANGES, stringResource(R.string.nav_ranges), Pair(Icons.Filled.SignalCellularAlt, Icons.Outlined.SignalCellularAlt)),
        Triple(AppDestination.OTP_API, stringResource(R.string.nav_otp_api), Pair(Icons.Filled.Key, Icons.Outlined.Key))
    )

    val visibleHomeTabId = if (uiState.showWebViews && uiState.currentDestination == AppDestination.HOME) {
        uiState.activeTab?.tabId
    } else {
        null
    }
    val hiddenBackgroundTabs = uiState.webTabs.filter { it.tabId != visibleHomeTabId }

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.currentDestination != AppDestination.WEB && hiddenBackgroundTabs.isNotEmpty()) {
            HiddenWebViewHost(
                webTabs = hiddenBackgroundTabs,
                password = uiState.inputPassword,
                webViewPool = webViewPool,
                onUpdateTabWebState = viewModel::updateTabWebState,
                onAccountCreated = viewModel::onWebAccountCreated,
                onAccountFailed = viewModel::onWebAccountFailed,
                onInvalidNumber = viewModel::onWebInvalidNumber
            )
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        navItems.forEach { (dest, label, icons) ->
                            val selected = uiState.currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = {
                                    NavItemIcon(
                                        dest = dest,
                                        selected = selected,
                                        selectedIcon = icons.first,
                                        unselectedIcon = icons.second,
                                        label = label,
                                        webCount = uiState.webTabs.size
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        navItems.forEach { (dest, label, icons) ->
                            val selected = uiState.currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = {
                                    NavItemIcon(
                                        dest = dest,
                                        selected = selected,
                                        selectedIcon = icons.first,
                                        unselectedIcon = icons.second,
                                        label = label,
                                        webCount = uiState.webTabs.size
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_rail_${dest.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (uiState.currentDestination) {
                        AppDestination.HOME -> {
                            HomeScreen(
                                uiState = uiState,
                                webViewPool = webViewPool,
                                onWebCountTextChanged = viewModel::updateWebCountText,
                                onWebCountSelected = viewModel::setWebCount,
                                onRangeChanged = viewModel::updateInputRange,
                                onPasswordChanged = viewModel::updateInputPassword,
                                onGeneratePassword = viewModel::generateStrongPassword,
                                onToggleAutoRequest = viewModel::toggleAutoRequestNumber,
                                onCreateAccountClick = viewModel::launchCreateAccount,
                                onRefreshBalance = viewModel::refreshBalance,
                                onOpenRanges = { viewModel.navigateTo(AppDestination.RANGES) },
                                onOpenApiSettings = { viewModel.navigateTo(AppDestination.OTP_API) },
                                onClearCreatedAccounts = viewModel::clearCreatedAccounts,
                                onCloseTab = viewModel::closeWebTab,
                                onSelectWebTab = viewModel::selectWebTab,
                                onSetShowWebViews = viewModel::setShowWebViews,
                                onUpdateTabWebState = viewModel::updateTabWebState,
                                onAccountCreated = viewModel::onWebAccountCreated,
                                onAccountFailed = viewModel::onWebAccountFailed,
                                onInvalidNumber = viewModel::onWebInvalidNumber,
                                onCopyMessage = viewModel::showSnackbar
                            )
                        }

                        AppDestination.WEB -> {
                            WebWorkspaceScreen(
                                uiState = uiState,
                                webViewPool = webViewPool,
                                webCommands = viewModel.webCommands,
                                onSelectTab = viewModel::selectWebTab,
                                onAddTab = viewModel::addExtraWebTab,
                                onCloseTab = viewModel::closeWebTab,
                                onLaunchDefault = viewModel::launchCreateAccount,
                                onUpdateTabWebState = viewModel::updateTabWebState,
                                onAccountCreated = viewModel::onWebAccountCreated,
                                onAccountFailed = viewModel::onWebAccountFailed,
                                onGoBack = viewModel::sendWebGoBack,
                                onGoForward = viewModel::sendWebGoForward,
                                onReload = viewModel::sendWebReload,
                                onResetSession = viewModel::sendWebResetSession,
                                onRequestNumber = viewModel::requestNumberForTab,
                                onStopOtp = viewModel::stopOtpPollingForTab,
                                onFillPassword = viewModel::sendFillPasswordToWeb,
                                onFillPhone = viewModel::sendFillPhoneToWeb,
                                onNavigateBackToHome = { viewModel.navigateTo(AppDestination.HOME) },
                                onCopyMessage = viewModel::showSnackbar
                            )
                        }

                        AppDestination.RANGES -> {
                            LiveRangesScreen(
                                uiState = uiState,
                                onSelectSubTab = viewModel::selectRangesSubTab,
                                onRefresh = viewModel::loadRangesForCurrentSubTab,
                                onSelectRange = { range ->
                                    viewModel.updateInputRange(range)
                                    viewModel.showSnackbar("Selected Range: $range")
                                    viewModel.navigateTo(AppDestination.HOME)
                                },
                                onNavigateBackToHome = { viewModel.navigateTo(AppDestination.HOME) }
                            )
                        }

                        AppDestination.OTP_API -> {
                            OtpHistorySettingsScreen(
                                uiState = uiState,
                                onRefreshHistory = viewModel::loadOtpHistory,
                                onNavigateBackToHome = { viewModel.navigateTo(AppDestination.HOME) },
                                onCopyMessage = viewModel::showSnackbar
                            )
                        }
                    }
                }
            }
        }
            }
        }
    }
}

@Composable
private fun NavItemIcon(
    dest: AppDestination,
    selected: Boolean,
    selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    webCount: Int
) {
    val icon = if (selected) selectedIcon else unselectedIcon
    if (dest == AppDestination.WEB && webCount > 0) {
        BadgedBox(
            badge = {
                Badge { Text(webCount.toString()) }
            }
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
    } else {
        Icon(imageVector = icon, contentDescription = label)
    }
}
