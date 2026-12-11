package com.spytube.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import com.spytube.app.R
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White

@Composable
fun WelcomeDialogOverlay(
    backdrop: Backdrop,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current

    // System Back dismisses the welcome modal cleanly
    BackHandler(onBack = onDismiss)

    // Scrim overlay that blocks pass-through touches and dismisses on outside tap
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .background(Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        // Centered Glass Modal (consumes inner taps so tapping card doesn't dismiss)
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
                Text(
                    text = "Welcome to SPYTube",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.md))

                Text(
                    text = "Experience smooth 120fps streaming with Liquid Glass optics and instant playback.",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))

                // Community links styled with neutral glass borders (locking #E50914 as sole CTA accent)
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/SPYxTube"))
                        context.startActivity(intent)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.md,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.cardBg,
                        contentColor = colors.textPrimary
                    )
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_telegram),
                        contentDescription = "Telegram",
                        tint = White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                    Text("Join Update Channel", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.md))

                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/mr_spyboy"))
                        context.startActivity(intent)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.md,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.cardBg,
                        contentColor = colors.textPrimary
                    )
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_instagram),
                        contentDescription = "Instagram",
                        tint = White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                    Text("Follow on Instagram", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))

                // Primary Brand CTA (#E50914)
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget),
                    shape = SpyTubeRadius.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentRed,
                        contentColor = White
                    )
                ) {
                    Icon(imageVector = Icons.Rounded.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                    Text("Start Watching", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
