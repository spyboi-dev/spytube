package com.spytube.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.models.CinefyCache
import com.spytube.app.models.GlobalNavState
import com.spytube.app.models.MediaItem
import com.spytube.app.models.UpdateManager
import com.spytube.app.models.WatchHistoryManager
import com.spytube.app.ui.components.ActivePlaybackSession
import com.spytube.app.ui.components.ExpandablePlayerSheet
import com.spytube.app.ui.components.GlassBottomNavigation
import com.spytube.app.ui.components.LocalGyroAngle
import com.spytube.app.ui.components.NavItem
import com.spytube.app.ui.components.WelcomeDialogOverlay
import com.spytube.app.ui.components.rememberGyroAngle
import com.spytube.app.ui.components.safeLayerBackdrop
import com.spytube.app.ui.screens.*
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.SpyTubeTheme
import com.spytube.app.ui.theme.White

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        // Optimized PRDownloader config for faster downloads
        val config = com.downloader.PRDownloaderConfig.newBuilder()
            .setReadTimeout(60_000)
            .setConnectTimeout(30_000)
            .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36")
            .build()
        com.downloader.PRDownloader.initialize(applicationContext, config)
        enable120fps()

        setContent {
            val gyroAngle = rememberGyroAngle()
            CompositionLocalProvider(LocalGyroAngle provides gyroAngle) {
                SpyTubeTheme {
                    var updateInfo by remember { mutableStateOf<UpdateManager.UpdateInfo?>(null) }
                    var showUpdateDialog by remember { mutableStateOf(false) }
                    var isDownloading by remember { mutableStateOf(false) }
                    val sharedBackdrop = rememberLayerBackdrop()
                    val context = LocalContext.current

                    // Check for updates on launch
                    LaunchedEffect(Unit) {
                        UpdateManager.checkForUpdate(context) { info ->
                            updateInfo = info
                            if (info.state != UpdateManager.UpdateState.NO_UPDATE) {
                                showUpdateDialog = true
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        AppNavHost(
                            backdrop = sharedBackdrop,
                            onMediaClick = { mediaItem ->
                                val intent = Intent(this@MainActivity, DetailActivity::class.java)
                                intent.putExtra("media", mediaItem)
                                startActivity(intent)
                            },
                            onPlayClick = { mediaItem ->
                                WatchHistoryManager.addToHistory(this@MainActivity, mediaItem)
                                val intent = Intent(this@MainActivity, PlayerActivity::class.java)
                                intent.putExtra("media", mediaItem)
                                startActivity(intent)
                            }
                        )

                        // Update Dialog
                        if (showUpdateDialog && updateInfo != null) {
                            UpdateDialog(
                                info = updateInfo!!,
                                isDownloading = isDownloading,
                                onUpgradeNow = {
                                    isDownloading = true
                                    Toast.makeText(context, "Downloading update...", Toast.LENGTH_SHORT).show()
                                    UpdateManager.downloadAndInstall(context, updateInfo!!.updateUrl) { _ ->
                                        isDownloading = false
                                    }
                                },
                                onDownloadFromWebsite = {
                                    UpdateManager.openWebsite(context)
                                },
                                onDismiss = {
                                    if (updateInfo?.state != UpdateManager.UpdateState.FORCE_UPDATE) {
                                        showUpdateDialog = false
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun enable120fps() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val display = display ?: windowManager.defaultDisplay
                val modes = display.supportedModes
                val bestMode = modes.maxByOrNull { it.refreshRate }
                if (bestMode != null) {
                    window.attributes = window.attributes.also { params ->
                        params.preferredDisplayModeId = bestMode.modeId
                    }
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val display = windowManager.defaultDisplay
                val modes = display.supportedModes
                val bestMode = modes.maxByOrNull { it.refreshRate }
                if (bestMode != null) {
                    window.attributes = window.attributes.also { params ->
                        params.preferredDisplayModeId = bestMode.modeId
                    }
                }
            }
        } catch (_: Exception) {
            // Silently fail on unsupported devices
        }
    }
}


@Composable
fun UpdateDialog(
    info: UpdateManager.UpdateInfo,
    isDownloading: Boolean,
    onUpgradeNow: () -> Unit,
    onDownloadFromWebsite: () -> Unit,
    onDismiss: () -> Unit
) {
    val isForce = info.state == UpdateManager.UpdateState.FORCE_UPDATE
    val colors = LocalSpyTubeColors.current

    Dialog(
        onDismissRequest = { if (!isForce) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isForce,
            dismissOnClickOutside = !isForce
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SpyTubeRadius.xl)
                .background(colors.cardBg)
                .border(width = 1.dp, color = colors.cardBorder, shape = SpyTubeRadius.xl)
                .padding(SpyTubeSpacing.xl)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(SpyTubeRadius.lg)
                        .background(colors.accentRed.copy(alpha = 0.16f))
                        .border(0.5.dp, colors.accentRed.copy(alpha = 0.4f), SpyTubeRadius.lg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isForce) Icons.Rounded.Warning else Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = colors.accentRed,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))

                Text(
                    text = if (isForce) "Update Required" else "Update Available",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))

                Box(
                    modifier = Modifier
                        .clip(SpyTubeRadius.md)
                        .background(colors.accentRed.copy(alpha = 0.16f))
                        .padding(horizontal = SpyTubeSpacing.md, vertical = SpyTubeSpacing.xs)
                ) {
                    Text(
                        text = "v${info.latestVersionName}",
                        color = colors.accentRed,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.md))

                Text(
                    text = if (isForce) {
                        info.forceMessage.ifEmpty {
                            "This version is no longer supported. Please update to continue using SPYTube."
                        }
                    } else {
                        "A new version of SPYTube is available with improvements and bug fixes."
                    },
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))

                Button(
                    onClick = onUpgradeNow,
                    enabled = !isDownloading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentRed,
                        disabledContainerColor = colors.accentRed.copy(alpha = 0.5f)
                    )
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = White,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                        Text("Downloading...", color = White, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                        Text("Update Now", fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))

                OutlinedButton(
                    onClick = onDownloadFromWebsite,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.pill,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = colors.textPrimary
                    )
                ) {
                    Icon(
                        Icons.Rounded.Language,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                    Text("Download from Website", fontWeight = FontWeight.Medium)
                }

                if (!isForce) {
                    Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = SpyTubeSpacing.MinTouchTarget)
                    ) {
                        Text(
                            "Maybe Later",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun AppNavHost(
    backdrop: LayerBackdrop,
    onMediaClick: (MediaItem) -> Unit,
    onPlayClick: (MediaItem) -> Unit
) {
    val currentTab by GlobalNavState.currentTab.collectAsState()
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val prefs = remember { context.getSharedPreferences("SPYTubePrefs", Context.MODE_PRIVATE) }
    var showWelcome by remember { mutableStateOf(prefs.getBoolean("is_first_launch_v1_3", true)) }

    // Intuitive back-stack exit: non-Home tabs pop to Home before exiting app
    BackHandler(enabled = currentTab != 0) {
        GlobalNavState.currentTab.value = 0
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
    ) {
        Crossfade(
            targetState = currentTab,
            animationSpec = tween(SpyTubeMotion.DurationFast),
            modifier = Modifier.fillMaxSize(),
            label = "tabCrossfade"
        ) { tab ->
            when (tab) {
                0 -> MainScreen(
                    backdrop = backdrop,
                    onMediaClick = onMediaClick,
                    onPlayClick = onPlayClick,
                    onSearchClick = { GlobalNavState.currentTab.value = 4 }
                )
                1 -> Box(Modifier.fillMaxSize().safeLayerBackdrop(backdrop)) {
                    MoviesSeriesScreen(onMediaClick = onMediaClick)
                }
                2 -> Box(Modifier.fillMaxSize().safeLayerBackdrop(backdrop)) {
                    LiveTvScreen()
                }
                3 -> Box(Modifier.fillMaxSize().safeLayerBackdrop(backdrop)) {
                    DownloadsScreen()
                }
                4 -> Box(Modifier.fillMaxSize()) {
                    SearchScreen(backdrop = backdrop, onMediaClick = onMediaClick)
                }
            }
        }

        GlassBottomNavigation(
            backdrop = backdrop,
            mainItems = listOf(
                NavItem("Home", if (currentTab == 0) Icons.Rounded.Home else Icons.Outlined.Home, currentTab == 0) {
                    if (currentTab == 0) {
                        GlobalNavState.homeRetapTrigger.value += 1
                    } else {
                        GlobalNavState.currentTab.value = 0
                    }
                },
                NavItem("Movies", if (currentTab == 1) Icons.Rounded.Movie else Icons.Outlined.Movie, currentTab == 1) {
                    GlobalNavState.currentTab.value = 1
                },
                NavItem("Live TV", if (currentTab == 2) Icons.Rounded.LiveTv else Icons.Outlined.LiveTv, currentTab == 2) {
                    GlobalNavState.currentTab.value = 2
                },
                NavItem("Offline", if (currentTab == 3) Icons.Rounded.Download else Icons.Outlined.Download, currentTab == 3) {
                    GlobalNavState.currentTab.value = 3
                }
            ),
            searchItem = NavItem("Search", if (currentTab == 4) Icons.Rounded.Search else Icons.Outlined.Search, currentTab == 4) {
                GlobalNavState.currentTab.value = 4
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        if (showWelcome) {
            WelcomeDialogOverlay(
                backdrop = backdrop,
                onDismiss = {
                    prefs.edit().putBoolean("is_first_launch_v1_3", false).apply()
                    showWelcome = false
                }
            )
        }
    }
}
