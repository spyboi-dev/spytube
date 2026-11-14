package com.spytube.app.ui.components

import android.app.Activity
import android.view.View
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.models.GlobalNavState
import com.spytube.app.ui.theme.SpyTubeTheme

object DetailNavBar {

    @JvmStatic
    fun setupOpticsGlassRoot(activity: Activity, nativeRoot: View, onMounted: () -> Unit) {
        val navComposeView = ComposeView(activity).apply {
            consumeWindowInsets = false
            clipChildren = false
            clipToPadding = false
            setContent {
                val gyroAngle = rememberGyroAngle()
                CompositionLocalProvider(
                    LocalGyroAngle provides gyroAngle,
                    LocalBackdropTargetView provides nativeRoot
                ) {
                    SpyTubeTheme {
                        val backdrop = rememberLayerBackdrop()
                        GlassBottomNavigation(
                            backdrop = backdrop,
                            mainItems = listOf(
                                NavItem("Home", Icons.Outlined.Home, false) { navigate(activity, 0) },
                                NavItem("Movies", Icons.Outlined.Movie, false) { navigate(activity, 1) },
                                NavItem("Live TV", Icons.Outlined.LiveTv, false) { navigate(activity, 2) },
                                NavItem("Offline", Icons.Outlined.Download, false) { navigate(activity, 3) }
                            ),
                            searchItem = NavItem("Search", Icons.Outlined.Search, false) { navigate(activity, 4) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        val rootHost = buildLiquidGlassOverlayHost(
            context = activity,
            backdropTargetView = nativeRoot,
            navOverlayView = navComposeView
        )
        activity.setContentView(rootHost)
        nativeRoot.post { onMounted() }
    }

    private fun navigate(activity: Activity, tabIndex: Int) {
        GlobalNavState.currentTab.value = tabIndex
        activity.finish()
        activity.overridePendingTransition(0, 0)
    }
}
