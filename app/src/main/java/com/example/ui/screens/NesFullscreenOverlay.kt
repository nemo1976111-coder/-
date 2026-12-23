package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.nes.ConnectedGamepad

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Hides Android system status & navigation bars in immersive sticky-swipe mode while [enabled]
 * is true, restoring them cleanly on exit or disposal. Guarded safely for headless JVM tests.
 */
@Composable
fun ImmersiveFullscreenEffect(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val window = view.context.findActivity()?.window
        if (window != null) {
            runCatching {
                val controller = WindowCompat.getInsetsController(window, view)
                if (enabled) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose {
            if (enabled && window != null) {
                runCatching {
                    WindowCompat.getInsetsController(window, view)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }
}

/**
 * Translucent floating top control bar rendered during immersive fullscreen NES play.
 * Uses horizontal scroll on narrow widths so every button keeps comfortable touch targets.
 */
@Composable
internal fun NesFullscreenFloatingBar(
    fps: Int,
    connectedGamepadCount: Int,
    isPaused: Boolean,
    isMuted: Boolean,
    fillStretch: Boolean,
    scanlinesEnabled: Boolean,
    showTouchOverlay: Boolean,
    hasQuickState: Boolean,
    onExitFullscreen: () -> Unit,
    onTogglePause: () -> Unit,
    onReset: () -> Unit,
    onToggleMute: () -> Unit,
    onQuickSave: () -> Unit,
    onQuickLoad: () -> Unit,
    onToggleAspect: () -> Unit,
    onToggleScanlines: () -> Unit,
    onToggleTouchOverlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentTint = MaterialTheme.colorScheme.primaryContainer
    val barBg = Color(0xFF10131A).copy(alpha = 0.78f)
    val idleTint = Color.White.copy(alpha = 0.90f)
    val disabledTint = Color.White.copy(alpha = 0.35f)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = barBg,
        modifier = modifier
            .displayCutoutPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
            .testTag("nes_fullscreen_toolbar")
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onExitFullscreen,
                modifier = Modifier.testTag("nes_exit_fullscreen_button")
            ) {
                Icon(
                    Icons.Default.FullscreenExit,
                    contentDescription = "خروج من ملء الشاشة",
                    tint = Color.White
                )
            }

            // Live FPS pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "$fps FPS",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }

            if (connectedGamepadCount > 0) {
                Spacer(modifier = Modifier.width(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1B5E20).copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("nes_fullscreen_controller_badge")
                ) {
                    Icon(
                        Icons.Default.SportsEsports,
                        contentDescription = "يد تحكم متصلة",
                        tint = Color(0xFFC8E6C9),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "${connectedGamepadCount}P",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            IconButton(
                onClick = onTogglePause,
                modifier = Modifier.testTag("nes_fs_pause_button")
            ) {
                Icon(
                    if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = if (isPaused) "استئناف" else "إيقاف مؤقت",
                    tint = if (isPaused) accentTint else idleTint
                )
            }

            IconButton(
                onClick = onReset,
                modifier = Modifier.testTag("nes_fs_reset_button")
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "إعادة التشغيل",
                    tint = idleTint
                )
            }

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.testTag("nes_fs_mute_button")
            ) {
                Icon(
                    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (isMuted) "تشغيل الصوت" else "كتم الصوت",
                    tint = if (isMuted) accentTint else idleTint
                )
            }

            IconButton(
                onClick = onQuickSave,
                modifier = Modifier.testTag("nes_fs_save_button")
            ) {
                Icon(
                    Icons.Default.BookmarkAdd,
                    contentDescription = "حفظ سريع",
                    tint = idleTint
                )
            }

            IconButton(
                onClick = onQuickLoad,
                enabled = hasQuickState,
                modifier = Modifier.testTag("nes_fs_load_button")
            ) {
                Icon(
                    Icons.Default.Restore,
                    contentDescription = "استرجاع الحفظ",
                    tint = if (hasQuickState) idleTint else disabledTint
                )
            }

            // 4:3 vs Fill screen toggle
            IconButton(
                onClick = onToggleAspect,
                modifier = Modifier.testTag("nes_aspect_button")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AspectRatio,
                        contentDescription = if (fillStretch) "نسبة 4:3 الأصلية" else "ملء الشاشة بالكامل",
                        tint = if (fillStretch) accentTint else idleTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            IconButton(
                onClick = onToggleScanlines,
                modifier = Modifier.testTag("nes_fs_crt_button")
            ) {
                Icon(
                    Icons.Default.Tv,
                    contentDescription = "خطوط CRT",
                    tint = if (scanlinesEnabled) accentTint else idleTint
                )
            }

            // Show / Hide virtual touch overlay toggle
            IconButton(
                onClick = onToggleTouchOverlay,
                modifier = Modifier.testTag("nes_toggle_touch_overlay_button")
            ) {
                Icon(
                    Icons.Default.TouchApp,
                    contentDescription = if (showTouchOverlay) "إخفاء أزرار اللمس" else "إظهار أزرار اللمس",
                    tint = if (showTouchOverlay) accentTint else Color.White.copy(alpha = 0.50f)
                )
            }
        }
    }
}

/**
 * Compact status card displayed inside the ROM library showing connected Bluetooth/USB gamepads
 * and button mappings, or a subtle hint that controllers plug-and-play automatically.
 */
@Composable
internal fun NesControllerStatusCard(
    gamepads: List<ConnectedGamepad>,
    modifier: Modifier = Modifier
) {
    val isConnected = gamepads.isNotEmpty()
    val containerColor = if (isConnected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val iconBg = if (isConnected) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val iconTint = if (isConnected) {
        MaterialTheme.colorScheme.onSecondary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (isConnected) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("nes_controller_status_badge")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(iconBg)
            ) {
                Icon(
                    Icons.Default.SportsEsports,
                    contentDescription = "حالة يد التحكم",
                    tint = iconTint,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (isConnected) {
                    val summary = gamepads.take(2).joinToString("  •  ") { "P${it.slot}: ${it.name}" }
                    Text(
                        text = if (gamepads.size == 1) "يد تحكم متصلة وجاهزة للعب" else "تم توصيل ${gamepads.size} أيدي تحكم (لاعب 1 و 2)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "A/× = A • B/○/□ = B • Y/R1/L1 = توربو • الأسهم أو الأنالوك = حركة",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f)
                    )
                } else {
                    Text(
                        text = "يدعم يد التحكم (بلوتوث / USB) تلقائياً",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Xbox • PlayStation • 8BitDo • USB — لاعب 1 و 2 مع وضع ملء الشاشة",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
