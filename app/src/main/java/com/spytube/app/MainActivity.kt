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
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.models.GlobalNavState
import com.spytube.app.models.MediaItem
import com.spytube.app.models.UpdateManager
import com.spytube.app.models.WatchHistoryManager
import com.spytube.app.ui.components.GlassBottomNavigation
import com.spytube.app.ui.components.GlassMaterial
import com.spytube.app.ui.components.LocalGyroAngle
import com.spytube.app.ui.components.NavItem
import com.spytube.app.ui.components.WelcomeDialogOverlay
import com.spytube.app.ui.components.rememberGyroAngle
import com.spytube.app.ui.components.safeGlass
import com.spytube.app.ui.components.safeLayerBackdrop
import com.spytube.app.ui.screens.*
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.SpyTubeTheme
import com.spytube.app.ui.theme.SystemUiHelper
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.rememberReducedMotion

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        SystemUiHelper.hideStatusBar(window)
        // Optimized PRDownloader config for faster downloads
        val config = com.downloader.PRDownloaderConfig.newBuilder()
            .setReadTimeout(60_000)
            .setConnectTimeout(30_000)
            .setUserAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36")
            .build()
        Thread { com.downloader.PRDownloader.initialize(applicationContext, config) }.start()
        enable120fps()

        val isModalOverlayVisible = mutableStateOf(false)
        val sharedGyroAngle = mutableStateOf<androidx.compose.runtime.State<Float>>(
            androidx.compose.runtime.mutableFloatStateOf(-45f)
        )

        val contentComposeView = ComposeView(this).apply {
            consumeWindowInsets = false
        }
        contentComposeView.setContent {
            val gyroAngle = rememberGyroAngle()
            SideEffect { sharedGyroAngle.value = gyroAngle }
            CompositionLocalProvider(LocalGyroAngle provides gyroAngle) {
                SpyTubeTheme {
                    var updateInfo by remember { mutableStateOf<UpdateManager.UpdateInfo?>(null) }
                    var showUpdateDialog by remember { mutableStateOf(false) }
                    var isDownloading by remember { mutableStateOf(false) }
                    var isWelcomeVisible by remember { mutableStateOf(false) }
                    val sharedBackdrop = rememberLayerBackdrop()
                    val context = LocalContext.current

                    LaunchedEffect(isWelcomeVisible, showUpdateDialog, updateInfo) {
                        isModalOverlayVisible.value =
                            isWelcomeVisible || (showUpdateDialog && updateInfo != null)
                    }

                    // Check for updates after first frames settle
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(1500)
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
                            showFloatingNav = !(isWelcomeVisible || (showUpdateDialog && updateInfo != null)),
                            onWelcomeVisibilityChange = { isWelcomeVisible = it },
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

                        // Update Dialog (Real Liquid Glass Overlay)
                        if (showUpdateDialog && updateInfo != null) {
                            UpdateDialog(
                                backdrop = sharedBackdrop,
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

        setContentView(contentComposeView)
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            SystemUiHelper.hideStatusBar(window)
        }
    }
}


@Composable
fun UpdateDialog(
    backdrop: Backdrop,
    info: UpdateManager.UpdateInfo,
    isDownloading: Boolean,
    onUpgradeNow: () -> Unit,
    onDownloadFromWebsite: () -> Unit,
    onDismiss: () -> Unit
) {
    val isForce = info.state == UpdateManager.UpdateState.FORCE_UPDATE
    val colors = LocalSpyTubeColors.current

    BackHandler(enabled = !isForce) {
        onDismiss()
    }

    // Liquid Glass Modal Scrim with optics
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(150f)
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (!isForce) onDismiss() }
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.88f)
                .safeGlass(
                    backdrop = backdrop,
                    shape = SpyTubeRadius.xl,
                    material = GlassMaterial.Sheet
                )
                .clip(SpyTubeRadius.xl)
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.22f),
                    shape = SpyTubeRadius.xl
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(SpyTubeSpacing.xl)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(SpyTubeRadius.lg)
                        .background(colors.accentRed.copy(alpha = 0.20f))
                        .border(1.dp, colors.accentRed.copy(alpha = 0.50f), SpyTubeRadius.lg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isForce) Icons.Rounded.Warning else Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = colors.accentRed,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))

                Text(
                    text = if (isForce) "Update Required" else "Update Available",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))

                // Bright, luminous glass version pill (crisp and readable)
                Box(
                    modifier = Modifier
                        .clip(SpyTubeRadius.pill)
                        .background(Color.White.copy(alpha = 0.18f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), SpyTubeRadius.pill)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "v${info.latestVersionName}",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.md))

                Text(
                    text = if (isForce) {
                        info.forceMessage.ifEmpty {
                            "This version is no longer supported. Please update to continue using SPYTube."
                        }
                    } else {
                        info.forceMessage.ifEmpty {
                            "A new version of SPYTube is available with improvements and bug fixes."
                        }
                    },
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))

                Button(
                    onClick = onUpgradeNow,
                    enabled = !isDownloading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget),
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
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.pill,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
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
    onPlayClick: (MediaItem) -> Unit,
    showFloatingNav: Boolean = true,
    onWelcomeVisibilityChange: (Boolean) -> Unit = {}
) {
    val currentTab by GlobalNavState.currentTab.collectAsState()
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val prefs = remember { context.getSharedPreferences("SPYTubePrefs", Context.MODE_PRIVATE) }
    var showWelcome by remember { mutableStateOf(prefs.getBoolean("is_first_launch_v1_3", true)) }

    LaunchedEffect(showWelcome) {
        onWelcomeVisibilityChange(showWelcome)
    }

    // Intuitive back-stack exit: non-Home tabs pop to Home before exiting app
    BackHandler(enabled = currentTab != 0) {
        GlobalNavState.currentTab.value = 0
    }

    // iOS tabBarMinimizeBehavior: scrolling down minimizes the bar to the
    // selected tab; scrolling up (or tapping the bar) expands it again.
    var navMinimized by remember { mutableStateOf(false) }
    LaunchedEffect(currentTab) { navMinimized = false }
    val navScrollConnection = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            private var accumulated = 0f
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                accumulated += available.y
                when {
                    accumulated < -240f -> { navMinimized = true; accumulated = 0f }
                    accumulated > 120f -> { navMinimized = false; accumulated = 0f }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
            .nestedScroll(navScrollConnection)
    ) {
        // Keep visited tabs composed: switching back restores scroll and data
        // instead of disposing the screen and refetching everything.
        val reducedMotion = rememberReducedMotion()
        var visitedTabs by remember { mutableStateOf(setOf(0)) }
        LaunchedEffect(currentTab) {
            if (currentTab !in visitedTabs) visitedTabs = visitedTabs + currentTab
        }

        @Composable
        fun TabLayer(tab: Int, selected: Boolean) {
            val layerAlpha by animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = if (reducedMotion) {
                    snap()
                } else {
                    tween(120, easing = SpyTubeMotion.EaseOutStrong)
                },
                label = "tabLayerAlpha"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (selected) 2f else 0f)
                    .graphicsLayer { alpha = layerAlpha }
                    .then(
                        if (selected) Modifier
                        else Modifier.clearAndSetSemantics {}
                    )
            ) {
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
        }

        visitedTabs.filter { it != currentTab }.forEach { tab ->
            key(tab) { TabLayer(tab, selected = false) }
        }
        // Touch blocker: hidden layers sit below this and never receive input;
        // the selected layer renders above it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                                .changes.forEach { it.consume() }
                        }
                    }
                }
        )
        key(currentTab) { TabLayer(currentTab, selected = true) }

        if (showFloatingNav) {
            // Scroll edge effect: content fades where it meets the glass bar
            // instead of colliding with it (Apple HIG, Layout > Visual hierarchy).
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(3f)
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.35f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.6f)
                            )
                        )
                    )
            )
            SpyTubeFloatingBottomNav(
                backdrop = backdrop,
                currentTab = currentTab,
                minimized = navMinimized,
                onExpand = { navMinimized = false },
                modifier = Modifier.align(Alignment.BottomCenter).zIndex(4f)
            )
        }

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

@Composable
fun SpyTubeFloatingBottomNav(
    backdrop: LayerBackdrop,
    currentTab: Int,
    minimized: Boolean = false,
    onExpand: () -> Unit = {},
    modifier: Modifier = Modifier
) {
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
        minimized = minimized,
        onExpand = onExpand,
        modifier = modifier
    )
}
