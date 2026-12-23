package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nes.NesButton
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Tactile multi-touch NES gamepad forced to LTR so D-Pad is always on the left
 * and B / A action buttons are always on the right.
 */
@Composable
internal fun NesControllerPad(
    onDirectionsChanged: (Int) -> Unit,
    onActionChanged: (Int) -> Unit,
    onTurboChanged: (Int) -> Unit,
    onMetaChanged: (Int) -> Unit,
    compact: Boolean = false,
    overlayMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var dpadMask by remember { mutableIntStateOf(0) }
    var abMask by remember { mutableIntStateOf(0) }
    var turboMask by remember { mutableIntStateOf(0) }
    var metaMask by remember { mutableIntStateOf(0) }

    val dpadSize = if (compact) 132.dp else 154.dp
    val actionBtnSize = if (compact) 58.dp else 66.dp

    val containerModifier = if (overlayMode) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(24.dp)
            )
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (overlayMode) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = if (overlayMode) 0.dp else 4.dp,
            modifier = containerModifier
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (overlayMode) 18.dp else 14.dp, vertical = if (compact) 8.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Smooth 8-way slideable D-Pad
                    NesDPad(
                        activeMask = dpadMask,
                        size = dpadSize,
                        overlayMode = overlayMode,
                        onMaskChanged = { next ->
                            if (next != dpadMask) {
                                if ((next and dpadMask.inv()) != 0) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                dpadMask = next
                                onDirectionsChanged(next)
                            }
                        }
                    )

                    // Right: Turbo mini buttons + classic B / A multi-touch pad
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HoldPillButton(
                                label = "TB",
                                pressed = (turboMask and NesButton.B) != 0,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onPressedChange = { down ->
                                    val next = if (down) turboMask or NesButton.B else turboMask and NesButton.B.inv()
                                    if (next != turboMask) {
                                        turboMask = next
                                        onTurboChanged(next)
                                    }
                                },
                                modifier = Modifier.testTag("nes_btn_turbo_b")
                            )
                            HoldPillButton(
                                label = "TA",
                                pressed = (turboMask and NesButton.A) != 0,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onPressedChange = { down ->
                                    val next = if (down) turboMask or NesButton.A else turboMask and NesButton.A.inv()
                                    if (next != turboMask) {
                                        turboMask = next
                                        onTurboChanged(next)
                                    }
                                },
                                modifier = Modifier.testTag("nes_btn_turbo_a")
                            )
                        }

                        NesActionCluster(
                            activeMask = abMask,
                            buttonSize = actionBtnSize,
                            overlayMode = overlayMode,
                            onMaskChanged = { next ->
                                if (next != abMask) {
                                    if ((next and abMask.inv()) != 0) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    abMask = next
                                    onActionChanged(next)
                                }
                            }
                        )
                    }
                }

                // Bottom center: SELECT & START classic angled pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HoldMetaButton(
                        label = "SELECT",
                        pressed = (metaMask and NesButton.SELECT) != 0,
                        onPressedChange = { down ->
                            val next = if (down) metaMask or NesButton.SELECT else metaMask and NesButton.SELECT.inv()
                            if (next != metaMask) {
                                if (down) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                metaMask = next
                                onMetaChanged(next)
                            }
                        },
                        modifier = Modifier.testTag("nes_btn_select")
                    )
                    Spacer(modifier = Modifier.width(22.dp))
                    HoldMetaButton(
                        label = "START",
                        pressed = (metaMask and NesButton.START) != 0,
                        onPressedChange = { down ->
                            val next = if (down) metaMask or NesButton.START else metaMask and NesButton.START.inv()
                            if (next != metaMask) {
                                if (down) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                metaMask = next
                                onMetaChanged(next)
                            }
                        },
                        modifier = Modifier.testTag("nes_btn_start")
                    )
                }
            }
        }
    }
}

@Composable
private fun NesDPad(
    activeMask: Int,
    size: Dp,
    overlayMode: Boolean = false,
    onMaskChanged: (Int) -> Unit
) {
    val baseColor = if (overlayMode) Color(0xFF1F2430).copy(alpha = 0.78f) else MaterialTheme.colorScheme.inverseSurface
    val rimColor = if (overlayMode) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val activeColor = MaterialTheme.colorScheme.primary
    val arrowIdle = if (overlayMode) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.55f)
    val arrowActive = MaterialTheme.colorScheme.onPrimary
    val padWellBg = if (overlayMode) {
        Color.Black.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(padWellBg)
            .then(
                if (overlayMode) Modifier.border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape) else Modifier
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        var mask = 0
                        val cx = this.size.width / 2f
                        val cy = this.size.height / 2f
                        val deadZone = this.size.width * 0.11f
                        for (change in pressed) {
                            val dx = change.position.x - cx
                            val dy = change.position.y - cy
                            if (hypot(dx, dy) >= deadZone) {
                                // Generous 8-way diagonal support (ratio > 0.42 enables both axes)
                                val ax = abs(dx)
                                val ay = abs(dy)
                                if (ax >= ay * 0.42f) {
                                    mask = mask or if (dx < 0) NesButton.LEFT else NesButton.RIGHT
                                }
                                if (ay >= ax * 0.42f) {
                                    mask = mask or if (dy < 0) NesButton.UP else NesButton.DOWN
                                }
                            }
                            change.consume()
                        }
                        onMaskChanged(mask)
                        if (pressed.isEmpty()) break
                    }
                }
            }
            .testTag("nes_dpad")
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val w = this.size.width
            val h = this.size.height
            val arm = w * 0.34f
            val left = (w - arm) / 2f
            val top = (h - arm) / 2f
            val cr = CornerRadius(arm * 0.2f, arm * 0.2f)

            // Cross silhouette
            drawRoundRect(baseColor, topLeft = Offset(left, 0f), size = Size(arm, h), cornerRadius = cr)
            drawRoundRect(baseColor, topLeft = Offset(0f, top), size = Size(w, arm), cornerRadius = cr)

            // Highlight active directions
            if ((activeMask and NesButton.UP) != 0) {
                drawRoundRect(activeColor, topLeft = Offset(left, 0f), size = Size(arm, top + 4f), cornerRadius = cr)
            }
            if ((activeMask and NesButton.DOWN) != 0) {
                drawRoundRect(activeColor, topLeft = Offset(left, top + arm - 4f), size = Size(arm, h - (top + arm) + 4f), cornerRadius = cr)
            }
            if ((activeMask and NesButton.LEFT) != 0) {
                drawRoundRect(activeColor, topLeft = Offset(0f, top), size = Size(left + 4f, arm), cornerRadius = cr)
            }
            if ((activeMask and NesButton.RIGHT) != 0) {
                drawRoundRect(activeColor, topLeft = Offset(left + arm - 4f, top), size = Size(w - (left + arm) + 4f, arm), cornerRadius = cr)
            }

            // Center pivot dimple
            drawCircle(rimColor, radius = arm * 0.24f, center = Offset(w / 2f, h / 2f))

            // Directional triangles
            val tSize = arm * 0.26f
            fun drawTri(cx: Float, cy: Float, dx: Float, dy: Float, color: Color) {
                val p = Path().apply {
                    moveTo(cx + dx * tSize, cy + dy * tSize)
                    lineTo(cx - dx * tSize - dy * tSize * 0.85f, cy - dy * tSize + dx * tSize * 0.85f)
                    lineTo(cx - dx * tSize + dy * tSize * 0.85f, cy - dy * tSize - dx * tSize * 0.85f)
                    close()
                }
                drawPath(p, color)
            }
            drawTri(w / 2f, top * 0.5f, 0f, -1f, if ((activeMask and NesButton.UP) != 0) arrowActive else arrowIdle)
            drawTri(w / 2f, h - top * 0.5f, 0f, 1f, if ((activeMask and NesButton.DOWN) != 0) arrowActive else arrowIdle)
            drawTri(left * 0.5f, h / 2f, -1f, 0f, if ((activeMask and NesButton.LEFT) != 0) arrowActive else arrowIdle)
            drawTri(w - left * 0.5f, h / 2f, 1f, 0f, if ((activeMask and NesButton.RIGHT) != 0) arrowActive else arrowIdle)
        }
    }
}

/**
 * Multi-touch B + A pad supporting both separate fingers and rolling a single thumb
 * across the gap between B (Run) and A (Jump) simultaneously!
 */
@Composable
private fun NesActionCluster(
    activeMask: Int,
    buttonSize: Dp,
    overlayMode: Boolean = false,
    onMaskChanged: (Int) -> Unit
) {
    val gap = 14.dp
    val totalW = buttonSize * 2 + gap
    val totalH = buttonSize + 18.dp
    val bPressed = (activeMask and NesButton.B) != 0
    val aPressed = (activeMask and NesButton.A) != 0

    Box(
        modifier = Modifier
            .size(width = totalW, height = totalH)
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        var mask = 0
                        val w = this.size.width.toFloat()
                        val h = this.size.height.toFloat()
                        val bCenter = Offset(w * 0.24f, h * 0.62f)
                        val aCenter = Offset(w * 0.76f, h * 0.38f)
                        val hitRadius = w * 0.34f
                        for (change in pressed) {
                            val pos = change.position
                            val dB = hypot(pos.x - bCenter.x, pos.y - bCenter.y)
                            val dA = hypot(pos.x - aCenter.x, pos.y - aCenter.y)
                            if (dB <= hitRadius) mask = mask or NesButton.B
                            if (dA <= hitRadius) mask = mask or NesButton.A
                            // Fallback if finger drifts slightly inside cluster bounds
                            if (dB > hitRadius && dA > hitRadius && pos.x in 0f..w && pos.y in 0f..h) {
                                mask = mask or if (pos.x < w / 2f) NesButton.B else NesButton.A
                            }
                            change.consume()
                        }
                        onMaskChanged(mask)
                        if (pressed.isEmpty()) break
                    }
                }
            }
    ) {
        RoundActionCap(
            label = "B",
            pressed = bPressed,
            size = buttonSize,
            overlayMode = overlayMode,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .testTag("nes_btn_b")
        )
        RoundActionCap(
            label = "A",
            pressed = aPressed,
            size = buttonSize,
            overlayMode = overlayMode,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .testTag("nes_btn_a")
        )
    }
}

@Composable
private fun RoundActionCap(
    label: String,
    pressed: Boolean,
    size: Dp,
    overlayMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg = when {
        pressed -> Color(0xFFFF4D4D)
        overlayMode -> Color(0xFFC92A2A).copy(alpha = 0.78f)
        else -> Color(0xFFC92A2A)
    }
    val borderColor = when {
        pressed -> Color.White.copy(alpha = 0.90f)
        overlayMode -> Color.White.copy(alpha = 0.36f)
        else -> Color.Black.copy(alpha = 0.25f)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .shadow(if (pressed || overlayMode) 0.dp else 5.dp, CircleShape)
            .clip(CircleShape)
            .background(bg)
            .border(
                width = if (overlayMode) 1.5.dp else 2.dp,
                color = borderColor,
                shape = CircleShape
            )
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun HoldPillButton(
    label: String,
    pressed: Boolean,
    accentColor: Color,
    onPressedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (pressed) accentColor else MaterialTheme.colorScheme.surfaceContainerHighest
    val fg = if (pressed) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = 50.dp, height = 28.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(50))
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val anyPressed = event.changes.any { it.pressed }
                        event.changes.forEach { it.consume() }
                        onPressedChange(anyPressed)
                        if (!anyPressed) break
                    }
                }
            }
    ) {
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HoldMetaButton(
    label: String,
    pressed: Boolean,
    onPressedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.82f)
    val fg = if (pressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.inverseOnSurface
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(width = 74.dp, height = 34.dp)
                .rotate(-10f)
                .clip(RoundedCornerShape(50))
                .background(bg)
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent()
                            val anyPressed = event.changes.any { it.pressed }
                            event.changes.forEach { it.consume() }
                            onPressedChange(anyPressed)
                            if (!anyPressed) break
                        }
                    }
                }
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}
