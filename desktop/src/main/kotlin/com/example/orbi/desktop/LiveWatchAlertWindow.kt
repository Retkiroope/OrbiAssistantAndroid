package com.example.orbi.desktop

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.example.orbi.DesktopLiveWatchAlert
import com.example.orbi.core.Lang
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbiTheme
import java.awt.Dimension
import java.awt.GraphicsEnvironment

private const val HUD_WIDTH = 430
private const val HUD_HEIGHT = 76

private fun computeTopCenterHudPosition(widthDp: Int): WindowPosition {
    return runCatching {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val gd = ge.defaultScreenDevice
        val bounds = gd.defaultConfiguration.bounds
        val x = bounds.x + ((bounds.width - widthDp) / 2).coerceAtLeast(16)
        val y = bounds.y + 22
        WindowPosition(x.dp, y.dp)
    }.getOrElse {
        WindowPosition(Alignment.TopCenter)
    }
}

/**
 * Focus-safe (`focusable = false` + `WS_EX_NOACTIVATE` + `WS_EX_TOOLWINDOW`) floating HUD pill
 * shown at top-center over games/apps whenever Live Screen Watch detects the target objective.
 */
@Composable
fun LiveWatchAlertWindow(
    alert: DesktopLiveWatchAlert,
    lang: Lang,
    icon: Painter?,
    onDismiss: () -> Unit,
) {
    val initialPos = remember { computeTopCenterHudPosition(HUD_WIDTH) }
    val hudState = rememberWindowState(
        size = DpSize(HUD_WIDTH.dp, HUD_HEIGHT.dp),
        position = initialPos,
    )

    Window(
        onCloseRequest = onDismiss,
        state = hudState,
        title = "Orbi Live Watch Alert",
        icon = icon,
        undecorated = true,
        transparent = false,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        LaunchedEffect(window) {
            window.minimumSize = Dimension(HUD_WIDTH, HUD_HEIGHT)
            window.background = java.awt.Color(0x0D, 0x11, 0x16)
            Win32Interop.styleFramelessPopup(
                window = window,
                focusable = false,
                borderBgrColorRef = 0x0000FFB8, // #B8FF00 lime in BGR
            )
        }

        OrbiTheme {
            val pulseTransition = rememberInfiniteTransition(label = "live_watch_hud_pulse")
            val dotAlpha by pulseTransition.animateFloat(
                initialValue = 0.45f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 550),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "hud_dot_alpha",
            )

            val whereSuffix = alert.where.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            val headline = "${alert.objective}$whereSuffix"
            val subtitle = alert.note.ifBlank {
                if (alert.ts.isNotBlank()) lang.t("Spotted at ${alert.ts}", "Havaittu klo ${alert.ts}")
                else lang.t("Detected on screen", "Havaittu näytöllä")
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0D1116))
                    .border(1.5.dp, Color(0xCCB8FF00), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = dotAlpha)),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = lang.t("FOUND", "LÖYTYI"),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = Color(0xFF0A0B0E),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                        if (alert.confidence > 0) {
                            Text(
                                text = "${alert.confidence}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFFF3F6FA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA9B4C7),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1A202C))
                        .border(1.dp, Color(0xFF2D3648), RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = lang.t("Dismiss", "Sulje"),
                        tint = Color(0xFF9EA8BC),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}
