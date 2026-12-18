package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.PhoneAuthViewModel
import com.example.auth.PhoneLoginScreen
import com.example.core.configureAppCheck
import com.example.data.PaymentAlert
import com.example.data.ThemeMode
import com.example.ui.EchoPayTab
import com.example.ui.EchoPayViewModel
import com.example.ui.components.AiParseSheet
import com.example.ui.components.AlertDetailSheet
import com.example.ui.components.NotificationDisclosureDialog
import com.example.ui.components.TestAlertSheet
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.InsightsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SoundboxScreen
import com.example.ui.theme.EchoPayTheme

class MainActivity : ComponentActivity() {
    private val viewModel: EchoPayViewModel by viewModels()
    private val authViewModel: PhoneAuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            EchoPayTheme(darkTheme = darkTheme) {
                EchoPayApp(
                    viewModel = viewModel,
                    authViewModel = authViewModel,
                    onOpenNotificationListenerSettings = {
                        val settingsIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        startActivity(settingsIntent)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshNotificationAccess()
    }
}

@Composable
private fun EchoPayApp(
    viewModel: EchoPayViewModel,
    authViewModel: PhoneAuthViewModel,
    onOpenNotificationListenerSettings: () -> Unit
) {
    val context = LocalContext.current
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val ttsStatus by viewModel.ttsStatus.collectAsStateWithLifecycle()
    val lastSpokenLine by viewModel.lastSpokenLine.collectAsStateWithLifecycle()
    val notificationAccessGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val insightState by viewModel.insightState.collectAsStateWithLifecycle()
    val parseState by viewModel.parseState.collectAsStateWithLifecycle()
    val scriptState by viewModel.scriptState.collectAsStateWithLifecycle()
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()

    var showDisclosure by remember { mutableStateOf(false) }
    var showTestAlertSheet by remember { mutableStateOf(false) }
    var showAiParseSheet by remember { mutableStateOf(false) }
    var selectedAlert by remember { mutableStateOf<PaymentAlert?>(null) }
    var showPhoneLoginFromSettings by remember { mutableStateOf(false) }

    LaunchedEffect(authState.isSignedIn) {
        if (authState.isSignedIn && showPhoneLoginFromSettings) {
            showPhoneLoginFromSettings = false
        }
    }

    val shouldShowLogin = showPhoneLoginFromSettings || (!authState.isSignedIn && !settings.hasSkippedLogin)

    if (shouldShowLogin) {
        if (showPhoneLoginFromSettings) {
            BackHandler { showPhoneLoginFromSettings = false }
        }
        PhoneLoginScreen(
            uiState = authState,
            showBackButton = showPhoneLoginFromSettings,
            onCountryCodeChange = authViewModel::updateCountryCode,
            onPhoneNumberChange = authViewModel::updatePhoneNumber,
            onOtpChange = authViewModel::updateOtpCode,
            onSendOtp = { activity -> authViewModel.sendOtp(activity, isResend = false) },
            onResendOtp = { activity -> authViewModel.sendOtp(activity, isResend = true) },
            onVerifyOtp = authViewModel::verifyOtp,
            onChangePhone = authViewModel::changePhoneNumber,
            onSkip = {
                viewModel.setHasSkippedLogin(true)
                showPhoneLoginFromSettings = false
            },
            onBack = { showPhoneLoginFromSettings = false }
        )
        return
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onOpenNotificationListenerSettings()
    }

    val openAccessFlow = {
        if (!settings.disclosureAccepted) {
            showDisclosure = true
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onOpenNotificationListenerSettings()
            }
        }
    }

    BackHandler(enabled = selectedTab != EchoPayTab.SOUNDBOX) {
        viewModel.selectTab(EchoPayTab.SOUNDBOX)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        EchoPayTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab, selected) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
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
                    NavigationRail(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        EchoPayTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab, selected) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (selectedTab) {
                        EchoPayTab.SOUNDBOX -> SoundboxScreen(
                            alerts = alerts,
                            settings = settings,
                            isSpeaking = isSpeaking,
                            ttsStatus = ttsStatus,
                            lastSpokenLine = lastSpokenLine,
                            notificationAccessGranted = notificationAccessGranted,
                            onToggleListening = { viewModel.setListeningEnabled(!settings.isListeningEnabled) },
                            onRequestNotificationAccess = openAccessFlow,
                            onOpenTestAlert = { showTestAlertSheet = true },
                            onOpenAiParse = { showAiParseSheet = true },
                            onStopSpeaking = viewModel::stopSpeaking,
                            onReplayLast = { viewModel.speakText(lastSpokenLine) },
                            onSelectAlert = { selectedAlert = it },
                            onReplayAlert = viewModel::replayAlert,
                            onSeeAllHistory = { viewModel.selectTab(EchoPayTab.HISTORY) }
                        )
                        EchoPayTab.HISTORY -> HistoryScreen(
                            alerts = alerts,
                            defaultCurrency = settings.currency,
                            onSelectAlert = { selectedAlert = it },
                            onReplayAlert = viewModel::replayAlert,
                            onClearAll = viewModel::clearHistory
                        )
                        EchoPayTab.INSIGHTS -> InsightsScreen(
                            alerts = alerts,
                            currency = settings.currency,
                            insightState = insightState,
                            onGenerateInsights = viewModel::generateDailyInsights,
                            onSpeakInsight = viewModel::speakText
                        )
                        EchoPayTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            notificationAccessGranted = notificationAccessGranted,
                            signedInPhone = authState.currentUserPhone,
                            onOpenPhoneLogin = { showPhoneLoginFromSettings = true },
                            onSignOut = {
                                authViewModel.signOut()
                                viewModel.setHasSkippedLogin(false)
                            },
                            onSetShopName = viewModel::setShopName,
                            onSetCurrency = viewModel::setCurrency,
                            onSetLanguage = viewModel::setVoiceLanguage,
                            onSetTone = viewModel::setVoiceTone,
                            onSetSpeechRate = viewModel::setSpeechRate,
                            onSetPitch = viewModel::setPitch,
                            onSetChimeEnabled = viewModel::setChimeEnabled,
                            onSetRepeatAnnouncement = viewModel::setRepeatAnnouncement,
                            onSetAnnounceSender = viewModel::setAnnounceSender,
                            onSetMinAmount = viewModel::setMinAmount,
                            onSetThemeMode = viewModel::setThemeMode,
                            onToggleAppPackage = viewModel::toggleAppPackage,
                            onPreviewVoice = viewModel::previewVoice,
                            onOpenNotificationAccess = openAccessFlow
                        )
                    }
                }
            }
        }
    }

    if (showDisclosure) {
        NotificationDisclosureDialog(
            onAccept = {
                viewModel.acceptDisclosure()
                showDisclosure = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onOpenNotificationListenerSettings()
                }
            },
            onDismiss = { showDisclosure = false }
        )
    }

    if (showTestAlertSheet) {
        TestAlertSheet(
            defaultCurrency = settings.currency,
            onTrigger = { amount, sender, app, currency ->
                viewModel.triggerTestAlert(amount, sender, app, currency)
            },
            onDismiss = { showTestAlertSheet = false }
        )
    }

    if (showAiParseSheet) {
        AiParseSheet(
            parseState = parseState,
            onParse = { text, autoSave -> viewModel.parseWithAi(text, autoSave) },
            onReset = viewModel::resetParseState,
            onDismiss = { showAiParseSheet = false }
        )
    }

    selectedAlert?.let { alert ->
        AlertDetailSheet(
            alert = alert,
            scriptState = scriptState,
            onReplay = { viewModel.replayAlert(alert) },
            onEnhanceScript = { viewModel.enhanceAnnouncementWithAi(alert) },
            onDelete = { viewModel.deleteAlert(alert.id) },
            onResetScriptState = viewModel::resetScriptState,
            onDismiss = { selectedAlert = null }
        )
    }
}

@Composable
private fun TabIcon(tab: EchoPayTab, selected: Boolean) {
    val icon = when (tab) {
        EchoPayTab.SOUNDBOX -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
        EchoPayTab.HISTORY -> if (selected) Icons.AutoMirrored.Rounded.ReceiptLong else Icons.AutoMirrored.Outlined.ReceiptLong
        EchoPayTab.INSIGHTS -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
        EchoPayTab.SETTINGS -> if (selected) Icons.Rounded.Tune else Icons.Outlined.Tune
    }
    Icon(imageVector = icon, contentDescription = tab.label)
}
