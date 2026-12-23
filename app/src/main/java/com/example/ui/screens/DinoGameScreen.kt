package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.random.Random

private enum class DinoObstacleKind {
    SMALL_CACTUS,
    DOUBLE_CACTUS,
    TALL_CACTUS,
    PTERODACTYL_LOW,
    PTERODACTYL_HIGH
}

private data class DinoObstacle(
    var x: Float,
    val width: Float,
    val height: Float,
    val elevationAboveGround: Float,
    val kind: DinoObstacleKind
)

private data class DinoCloud(
    var x: Float,
    val yFraction: Float,
    val width: Float
)

private const val DINO_PREFS = "maktabati_dino_prefs"
private const val KEY_DINO_HIGH_SCORE = "dino_high_score"

@Composable
fun DinoGameScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(DINO_PREFS, Context.MODE_PRIVATE)
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isGameOver by remember { mutableStateOf(false) }
    var isDucking by remember { mutableStateOf(false) }

    var score by remember { mutableIntStateOf(0) }
    var highScore by remember { mutableIntStateOf(prefs.getInt(KEY_DINO_HIGH_SCORE, 0)) }
    var distanceAccum by remember { mutableFloatStateOf(0f) }

    var dinoY by remember { mutableFloatStateOf(0f) } // Height above ground (>= 0)
    var dinoVy by remember { mutableFloatStateOf(0f) }
    var runPhase by remember { mutableFloatStateOf(0f) }
    var groundOffset by remember { mutableFloatStateOf(0f) }

    val obstacles = remember { mutableStateListOf<DinoObstacle>() }
    val clouds = remember {
        mutableStateListOf(
            DinoCloud(x = 180f, yFraction = 0.20f, width = 76f),
            DinoCloud(x = 520f, yFraction = 0.32f, width = 94f),
            DinoCloud(x = 840f, yFraction = 0.16f, width = 64f)
        )
    }
    var canvasWidth by remember { mutableFloatStateOf(900f) }
    var spawnCooldown by remember { mutableFloatStateOf(0.9f) }

    fun resetAndStart() {
        obstacles.clear()
        dinoY = 0f
        dinoVy = 0f
        isDucking = false
        distanceAccum = 0f
        score = 0
        spawnCooldown = 0.85f
        isGameOver = false
        isPlaying = true
    }

    fun triggerJump() {
        if (!isPlaying) {
            resetAndStart()
            dinoVy = 1120f
            return
        }
        if (dinoY <= 2f) {
            isDucking = false
            dinoVy = 1120f
        }
    }

    LaunchedEffect(isPlaying, isGameOver) {
        if (!isPlaying || isGameOver) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        val gravity = -2950f
        while (isPlaying && !isGameOver) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
            lastNanos = now

            val speed = (430f + score * 0.45f).coerceAtMost(980f)
            groundOffset = (groundOffset + speed * dt) % 48f
            runPhase += dt * (12f + speed / 120f)

            // Vertical jump physics (fast-fall when ducking mid-air)
            val effectiveGravity = if (isDucking && dinoY > 0f) gravity * 2.2f else gravity
            if (dinoY > 0f || dinoVy > 0f) {
                dinoVy += effectiveGravity * dt
                dinoY += dinoVy * dt
                if (dinoY <= 0f) {
                    dinoY = 0f
                    dinoVy = 0f
                }
            }

            // Score progression
            distanceAccum += speed * dt * 0.032f
            val newScore = distanceAccum.toInt()
            if (newScore != score) {
                score = newScore
                if (newScore > highScore) {
                    highScore = newScore
                    prefs.edit().putInt(KEY_DINO_HIGH_SCORE, newScore).apply()
                }
            }

            // Update clouds
            for (i in clouds.indices) {
                val c = clouds[i]
                val nextX = c.x - (speed * 0.22f) * dt
                clouds[i] = if (nextX + c.width < -20f) {
                    c.copy(x = canvasWidth + 40f + Random.nextFloat() * 140f)
                } else {
                    c.copy(x = nextX)
                }
            }

            // Move & prune obstacles
            for (i in obstacles.lastIndex downTo 0) {
                val obs = obstacles[i]
                val speedMul = if (obs.kind == DinoObstacleKind.PTERODACTYL_LOW ||
                    obs.kind == DinoObstacleKind.PTERODACTYL_HIGH
                ) 1.12f else 1.0f
                val nextX = obs.x - speed * speedMul * dt
                if (nextX + obs.width < -40f) {
                    obstacles.removeAt(i)
                } else {
                    obstacles[i] = obs.copy(x = nextX)
                }
            }

            // Spawn new obstacle
            spawnCooldown -= dt
            if (spawnCooldown <= 0f) {
                val canBird = score >= 180
                val kind = when (Random.nextInt(if (canBird) 5 else 3)) {
                    0 -> DinoObstacleKind.SMALL_CACTUS
                    1 -> DinoObstacleKind.DOUBLE_CACTUS
                    2 -> DinoObstacleKind.TALL_CACTUS
                    3 -> DinoObstacleKind.PTERODACTYL_LOW
                    else -> DinoObstacleKind.PTERODACTYL_HIGH
                }
                val newObs = when (kind) {
                    DinoObstacleKind.SMALL_CACTUS -> DinoObstacle(
                        x = canvasWidth + 40f,
                        width = 34f,
                        height = 56f,
                        elevationAboveGround = 0f,
                        kind = kind
                    )
                    DinoObstacleKind.DOUBLE_CACTUS -> DinoObstacle(
                        x = canvasWidth + 40f,
                        width = 68f,
                        height = 52f,
                        elevationAboveGround = 0f,
                        kind = kind
                    )
                    DinoObstacleKind.TALL_CACTUS -> DinoObstacle(
                        x = canvasWidth + 40f,
                        width = 40f,
                        height = 76f,
                        elevationAboveGround = 0f,
                        kind = kind
                    )
                    DinoObstacleKind.PTERODACTYL_LOW -> DinoObstacle(
                        x = canvasWidth + 40f,
                        width = 58f,
                        height = 34f,
                        elevationAboveGround = 44f, // Duck to dodge or jump over
                        kind = kind
                    )
                    DinoObstacleKind.PTERODACTYL_HIGH -> DinoObstacle(
                        x = canvasWidth + 40f,
                        width = 58f,
                        height = 34f,
                        elevationAboveGround = 88f,
                        kind = kind
                    )
                }
                obstacles.add(newObs)
                val minGap = (0.72f - (score / 4000f)).coerceAtLeast(0.46f)
                spawnCooldown = minGap + Random.nextFloat() * 0.72f
            }

            // Forgiving hitbox collision check
            val dinoLeft = 88f
            val dinoW = if (isDucking && dinoY <= 2f) 76f else 54f
            val dinoH = if (isDucking && dinoY <= 2f) 38f else 68f
            val dL = dinoLeft + 10f
            val dR = dinoLeft + dinoW - 10f
            val dB = dinoY + 6f
            val dT = dinoY + dinoH - 6f

            for (obs in obstacles) {
                val oL = obs.x + 6f
                val oR = obs.x + obs.width - 6f
                val oB = obs.elevationAboveGround + 4f
                val oT = obs.elevationAboveGround + obs.height - 4f
                if (dR > oL && dL < oR && dT > oB && dB < oT) {
                    isGameOver = true
                    isPlaying = false
                    break
                }
            }
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val skyBottomColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val inkColor = MaterialTheme.colorScheme.onSurface
    val mutedInk = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("dino_game_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ElevatedCard(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Icon(
                                imageVector = Icons.Default.SportsEsports,
                                contentDescription = "لعبة الديناصور",
                                tint = primaryColor,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "الديناصور العداء",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "اقفز فوق الصبار وانحنِ تحت الطيور",
                                style = MaterialTheme.typography.labelSmall,
                                color = mutedInk
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = String.format(Locale.US, "%05d", score),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("dino_score_text")
                            )
                            Text(
                                text = String.format(Locale.US, "HI %05d", highScore),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = mutedInk
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(surfaceColor)
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { triggerJump() })
                        }
                        .testTag("dino_game_canvas")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        canvasWidth = size.width
                        val groundY = size.height * 0.78f

                        // Subtle horizon strip
                        drawRect(
                            color = skyBottomColor.copy(alpha = 0.55f),
                            topLeft = Offset(0f, groundY),
                            size = Size(size.width, size.height - groundY)
                        )

                        // Clouds
                        clouds.forEach { cloud ->
                            val cy = size.height * cloud.yFraction
                            drawRoundRect(
                                color = mutedInk.copy(alpha = 0.16f),
                                topLeft = Offset(cloud.x, cy),
                                size = Size(cloud.width, 18f),
                                cornerRadius = CornerRadius(9f, 9f)
                            )
                            drawRoundRect(
                                color = mutedInk.copy(alpha = 0.16f),
                                topLeft = Offset(cloud.x + cloud.width * 0.2f, cy - 10f),
                                size = Size(cloud.width * 0.56f, 16f),
                                cornerRadius = CornerRadius(8f, 8f)
                            )
                        }

                        // Ground track + scrolling pebbles
                        drawLine(
                            color = inkColor.copy(alpha = 0.55f),
                            start = Offset(0f, groundY),
                            end = Offset(size.width, groundY),
                            strokeWidth = 3f
                        )
                        var pebbleX = -groundOffset
                        var idx = 0
                        while (pebbleX < size.width) {
                            val w = if (idx % 3 == 0) 14f else 6f
                            val yOff = if (idx % 2 == 0) 12f else 22f
                            drawRect(
                                color = mutedInk.copy(alpha = 0.42f),
                                topLeft = Offset(pebbleX, groundY + yOff),
                                size = Size(w, 3f)
                            )
                            pebbleX += 48f
                            idx++
                        }

                        // Obstacles
                        obstacles.forEach { obs ->
                            val obsBottom = groundY - obs.elevationAboveGround
                            when (obs.kind) {
                                DinoObstacleKind.SMALL_CACTUS,
                                DinoObstacleKind.DOUBLE_CACTUS,
                                DinoObstacleKind.TALL_CACTUS -> {
                                    drawCactus(
                                        x = obs.x,
                                        groundY = obsBottom,
                                        width = obs.width,
                                        height = obs.height,
                                        color = secondaryColor
                                    )
                                }
                                DinoObstacleKind.PTERODACTYL_LOW,
                                DinoObstacleKind.PTERODACTYL_HIGH -> {
                                    drawPterodactyl(
                                        x = obs.x,
                                        bottomY = obsBottom,
                                        width = obs.width,
                                        height = obs.height,
                                        wingUp = ((runPhase.toInt()) % 2 == 0),
                                        color = tertiaryColor
                                    )
                                }
                            }
                        }

                        // T-Rex Player
                        drawPixelDino(
                            x = 88f,
                            groundY = groundY - dinoY,
                            isDucking = isDucking && dinoY <= 2f,
                            isDead = isGameOver,
                            legStep = ((runPhase.toInt()) % 2 == 0) && isPlaying && dinoY <= 2f,
                            bodyColor = primaryColor,
                            eyeColor = surfaceColor
                        )
                    }

                    if (!isPlaying && !isGameOver) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            tonalElevation = 4.dp,
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "اضغط للبدء والقفز",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = { resetAndStart() },
                                    modifier = Modifier.testTag("dino_start_button")
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("ابدأ اللعب")
                                }
                            }
                        }
                    }

                    if (isGameOver) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            tonalElevation = 6.dp,
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "انتهت الجولة!",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "النقاط: $score  •  الأعلى: $highScore",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = mutedInk
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { resetAndStart() },
                                    modifier = Modifier.testTag("dino_restart_button")
                                ) {
                                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("العب مجدداً")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = { isDucking = !isDucking },
                        shape = RoundedCornerShape(14.dp),
                        colors = if (isDucking) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("dino_duck_button")
                    ) {
                        Icon(Icons.Default.ArrowDownward, null, Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isDucking) "واقف" else "انحناء", fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = { triggerJump() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(52.dp)
                            .testTag("dino_jump_button")
                    ) {
                        Icon(Icons.Default.ArrowUpward, null, Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("قفز", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawPixelDino(
    x: Float,
    groundY: Float,
    isDucking: Boolean,
    isDead: Boolean,
    legStep: Boolean,
    bodyColor: Color,
    eyeColor: Color
) {
    if (isDucking) {
        // Low stretched ducking silhouette
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(x, groundY - 38f),
            size = Size(52f, 24f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(x + 44f, groundY - 40f),
            size = Size(32f, 20f),
            cornerRadius = CornerRadius(5f, 5f)
        )
        drawRect(color = eyeColor, topLeft = Offset(x + 56f, groundY - 35f), size = Size(5f, 5f))
        // Tail
        drawRect(color = bodyColor, topLeft = Offset(x - 12f, groundY - 34f), size = Size(16f, 10f))
        // Legs
        val leg1 = if (legStep) 10f else 14f
        val leg2 = if (legStep) 14f else 10f
        drawRect(color = bodyColor, topLeft = Offset(x + 16f, groundY - 14f), size = Size(8f, leg1))
        drawRect(color = bodyColor, topLeft = Offset(x + 30f, groundY - 14f), size = Size(8f, leg2))
        return
    }

    // Tail
    drawRect(color = bodyColor, topLeft = Offset(x - 10f, groundY - 42f), size = Size(14f, 14f))
    drawRect(color = bodyColor, topLeft = Offset(x - 16f, groundY - 48f), size = Size(10f, 10f))
    // Torso
    drawRoundRect(
        color = bodyColor,
        topLeft = Offset(x + 2f, groundY - 44f),
        size = Size(32f, 30f),
        cornerRadius = CornerRadius(6f, 6f)
    )
    // Tiny arm
    drawRect(color = bodyColor, topLeft = Offset(x + 32f, groundY - 36f), size = Size(10f, 5f))
    // Neck & Head
    drawRoundRect(
        color = bodyColor,
        topLeft = Offset(x + 22f, groundY - 68f),
        size = Size(32f, 24f),
        cornerRadius = CornerRadius(6f, 6f)
    )
    // Jaw cutout
    drawRect(color = eyeColor, topLeft = Offset(x + 40f, groundY - 50f), size = Size(14f, 4f))
    // Eye
    if (isDead) {
        drawCircle(color = eyeColor, radius = 4.5f, center = Offset(x + 33f, groundY - 60f))
        drawCircle(color = bodyColor, radius = 2f, center = Offset(x + 33f, groundY - 60f))
    } else {
        drawRect(color = eyeColor, topLeft = Offset(x + 31f, groundY - 62f), size = Size(5f, 5f))
    }
    // Legs
    val leftH = if (legStep) 10f else 15f
    val rightH = if (legStep) 15f else 10f
    drawRect(color = bodyColor, topLeft = Offset(x + 8f, groundY - 15f), size = Size(8f, leftH))
    drawRect(color = bodyColor, topLeft = Offset(x + 22f, groundY - 15f), size = Size(8f, rightH))
}

private fun DrawScope.drawCactus(
    x: Float,
    groundY: Float,
    width: Float,
    height: Float,
    color: Color
) {
    val trunkW = (width * 0.36f).coerceIn(10f, 16f)
    val centerX = x + (width - trunkW) / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(centerX, groundY - height),
        size = Size(trunkW, height),
        cornerRadius = CornerRadius(5f, 5f)
    )
    // Left arm
    drawRoundRect(
        color = color,
        topLeft = Offset(x + 2f, groundY - height * 0.72f),
        size = Size(trunkW * 0.78f, height * 0.34f),
        cornerRadius = CornerRadius(4f, 4f)
    )
    drawRect(
        color = color,
        topLeft = Offset(x + 2f, groundY - height * 0.48f),
        size = Size(centerX - x, trunkW * 0.6f)
    )
    // Right arm
    drawRoundRect(
        color = color,
        topLeft = Offset(x + width - trunkW * 0.85f, groundY - height * 0.82f),
        size = Size(trunkW * 0.78f, height * 0.38f),
        cornerRadius = CornerRadius(4f, 4f)
    )
    drawRect(
        color = color,
        topLeft = Offset(centerX + trunkW * 0.5f, groundY - height * 0.54f),
        size = Size(width * 0.45f, trunkW * 0.6f)
    )
}

private fun DrawScope.drawPterodactyl(
    x: Float,
    bottomY: Float,
    width: Float,
    height: Float,
    wingUp: Boolean,
    color: Color
) {
    val bodyY = bottomY - height * 0.55f
    // Beak + head + body
    val path = Path().apply {
        moveTo(x, bodyY)
        lineTo(x + width * 0.32f, bodyY - 8f)
        lineTo(x + width * 0.88f, bodyY - 4f)
        lineTo(x + width, bodyY + 4f)
        lineTo(x + width * 0.32f, bodyY + 8f)
        close()
    }
    drawPath(path = path, color = color)
    // Flapping wing
    val wingY = if (wingUp) bodyY - height * 0.55f else bodyY + height * 0.45f
    val wingPath = Path().apply {
        moveTo(x + width * 0.34f, bodyY)
        lineTo(x + width * 0.54f, wingY)
        lineTo(x + width * 0.72f, bodyY)
        close()
    }
    drawPath(path = wingPath, color = color)
}
