package com.spytube.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.spytube.app.ui.components.GlassMaterial
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.components.safeGlass

// iOS navigation bar pattern: a large title on top-level screens collapses
// into a small centered title inside a glass bar as content scrolls under
// it. Detail screens use the inline bar only.

@Composable
fun rememberTitleCollapsed(listState: LazyListState): Boolean {
    val collapsed by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > 480
        }
    }
    return collapsed
}

@Composable
fun IosLargeTitle(title: String, modifier: Modifier = Modifier) {
    val colors = LocalSpyTubeColors.current
    Text(
        text = title,
        color = colors.textPrimary,
        style = MaterialTheme.typography.displayLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SpyTubeSpacing.lg,
                end = SpyTubeSpacing.lg,
                top = SpyTubeSpacing.sm,
                bottom = SpyTubeSpacing.xs
            )
    )
}

@Composable
fun IosInlineNavBar(
    title: String,
    visible: Boolean,
    backdrop: Backdrop? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalSpyTubeColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .then(
                    if (backdrop != null) {
                        Modifier.safeGlass(
                            backdrop = backdrop,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                            material = GlassMaterial.Thin,
                            blurRadius = 20.dp
                        )
                    } else {
                        Modifier.background(
                            colors.glassSurface,
                            androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
                        )
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = SpyTubeSpacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
