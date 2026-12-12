package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private data class StarNode3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val isAnchor: Boolean,   // Anchor stars form constellation links; dust stars create cloud volume
    val magnitude: Float,    // Brightness & flare scale
    val colorSlot: Int,      // 0 = primary, 1 = secondary, 2 = tertiary
    val phaseOffset: Float
)

private data class StarFilament(
    val from: Int,
    val to: Int,
    val curveBend: Float,
    val pulseOffset: Float,
    val isVoiceBridge: Boolean
)

private fun buildStarCloudGraph(): Pair<List<StarNode3D>, List<StarFilament>> {
    val stars = ArrayList<StarNode3D>(68)
    val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()

    // 30 Constellation Anchor Stars arranged in a 3D swirling nebula cloud
    for (i in 0 until 30) {
        val t = (i + 0.5f) / 30f
        val yBase = 1f - 2f * t
        val radiusAtY = sqrt((1f - yBase * yBase).coerceAtLeast(0f))
        val spiralTwist = goldenAngle * i + (i % 5) * 0.22f
        val shellRadius = when {
            i < 7 -> 0.28f + (i % 3) * 0.08f   // Inner luminous star cluster
            i < 19 -> 0.58f + (i % 4) * 0.07f  // Mid nebula arms
            else -> 0.84f + (i % 3) * 0.06f    // Outer constellation halo
        }
        stars += StarNode3D(
            x = cos(spiralTwist) * radiusAtY * shellRadius,
            y = yBase * shellRadius * 0.94f,
            z = sin(spiralTwist) * radiusAtY * shellRadius,
            isAnchor = true,
            magnitude = if (i < 7) 1.25f else 0.85f + (i % 3) * 0.18f,
            colorSlot = i % 3,
            phaseOffset = (i * 0.79f) % (2f * PI.toFloat())
        )
    }

    // 38 Micro Stardust Stars filling the nebula cloud & drifting edges
    for (k in 0 until 38) {
        val idx = k + 30
        val t = (k + 0.35f) / 38f
        val yBase = 1f - 2f * t
        val radiusAtY = sqrt((1f - yBase * yBase).coerceAtLeast(0f))
        val theta = goldenAngle * idx * 1.37f + (k % 7) * 0.31f
        val cloudRadius = 0.20f + ((k * 17) % 100) / 100f * 0.86f
        stars += StarNode3D(
            x = cos(theta) * radiusAtY * cloudRadius,
            y = yBase * cloudRadius,
            z = sin(theta) * radiusAtY * cloudRadius,
            isAnchor = false,
            magnitude = 0.38f + ((k * 13) % 10) * 0.045f,
            colorSlot = (k + 1) % 3,
            phaseOffset = (idx * 1.13f) % (2f * PI.toFloat())
        )
    }

    // Interconnect anchor stars into constellation filaments + voice-activated starburst bridges
    val filaments = ArrayList<StarFilament>(84)
    val seenPairs = HashSet<Long>()

    fun addFilament(a: Int, b: Int, voiceBridge: Boolean) {
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        if (lo == hi) return
        val key = (lo.toLong() shl 16) or hi.toLong()
        if (!seenPairs.add(key)) return
        val sign = if ((lo + hi) % 2 == 0) 1f else -1f
        val bend = sign * (0.09f + ((lo * 7 + hi * 11) % 9) * 0.015f)
        val pulseOffset = ((lo * 19 + hi * 31) % 100) / 100f
        filaments += StarFilament(
            from = lo,
            to = hi,
            curveBend = bend,
            pulseOffset = pulseOffset,
            isVoiceBridge = voiceBridge
        )
    }

    val anchorCount = 30
    for (i in 0 until anchorCount) {
        val a = stars[i]
        val nearest = (0 until anchorCount)
            .filter { it != i }
            .sortedBy { j ->
                val b = stars[j]
                val dx = a.x - b.x
                val dy = a.y - b.y
                val dz = a.z - b.z
                dx * dx + dy * dy + dz * dz
            }
        // Nearest 2–3 stars form persistent constellation threads
        nearest.take(2).forEach { j -> addFilament(i, j, voiceBridge = false) }
        if (i % 2 == 0 && nearest.size > 2) {
            addFilament(i, nearest[2], voiceBridge = false)
        }
        // Longer-range starlight bridges ignite dynamically when someone speaks
        if (nearest.size > 5) {
            addFilament(i, nearest[4], voiceBridge = true)
            if (i % 2 == 0) {
                addFilament(i, nearest[5], voiceBridge = true)
            }
        }
    }

    return stars to filaments
}

private fun DrawScope.drawStarFlare(
    center: Offset,
    coreRadius: Float,
    flareLength: Float,
    starColor: Color,
    alpha: Float,
    drawDiagonalRays: Boolean
) {
    // Soft stellar corona glow
    val haloRadius = coreRadius * 3.8f + flareLength * 0.35f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (alpha * 0.85f).coerceIn(0f, 0.95f)),
                starColor.copy(alpha = (alpha * 0.55f).coerceIn(0f, 0.78f)),
                starColor.copy(alpha = (alpha * 0.14f).coerceIn(0f, 0.25f)),
                Color.Transparent
            ),
            center = center,
            radius = haloRadius
        ),
        center = center,
        radius = haloRadius
    )

    // 4-point celestial diffraction spikes
    if (flareLength > 1.2f) {
        val rayAlpha = (alpha * 0.82f).coerceIn(0f, 0.92f)
        val rayStroke = (coreRadius * 0.52f).coerceAtLeast(0.8f)

        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, starColor.copy(alpha = rayAlpha), Color.White.copy(alpha = rayAlpha), starColor.copy(alpha = rayAlpha), Color.Transparent),
                startX = center.x - flareLength,
                endX = center.x + flareLength
            ),
            start = Offset(center.x - flareLength, center.y),
            end = Offset(center.x + flareLength, center.y),
            strokeWidth = rayStroke,
            cap = StrokeCap.Round
        )
        drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, starColor.copy(alpha = rayAlpha), Color.White.copy(alpha = rayAlpha), starColor.copy(alpha = rayAlpha), Color.Transparent),
                startY = center.y - flareLength,
                endY = center.y + flareLength
            ),
            start = Offset(center.x, center.y - flareLength),
            end = Offset(center.x, center.y + flareLength),
            strokeWidth = rayStroke,
            cap = StrokeCap.Round
        )

        if (drawDiagonalRays) {
            val diag = flareLength * 0.52f
            val diagColor = Color.White.copy(alpha = (rayAlpha * 0.55f).coerceIn(0f, 0.65f))
            drawLine(
                color = diagColor,
                start = Offset(center.x - diag, center.y - diag),
                end = Offset(center.x + diag, center.y + diag),
                strokeWidth = rayStroke * 0.65f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = diagColor,
                start = Offset(center.x - diag, center.y + diag),
                end = Offset(center.x + diag, center.y - diag),
                strokeWidth = rayStroke * 0.65f,
                cap = StrokeCap.Round
            )
        }
    }

    // Bright pinpoint star core
    drawCircle(
        color = Color.White.copy(alpha = alpha.coerceIn(0.15f, 1f)),
        radius = coreRadius,
        center = center
    )
}

@Composable
fun ElizaOrb(
    isListening: Boolean,
    isThinking: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    orbSize: Dp,
    onClick: () -> Unit,
    @Suppress("UNUSED_PARAMETER") featherEdges: Boolean = false,
    modifier: Modifier = Modifier
) {
    val clampedRms = rmsLevel.coerceIn(0f, 1f)
    val smoothRms by animateFloatAsState(
        targetValue = if (isListening) clampedRms else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "smooth_rms"
    )

    val isActive = isListening || isThinking || isSpeaking
    val activityLevel by animateFloatAsState(
        targetValue = when {
            isListening -> 0.55f + smoothRms * 0.45f
            isSpeaking -> 0.80f
            isThinking -> 0.74f
            else -> 0.25f
        },
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "star_activity"
    )

    val rmsScale by animateFloatAsState(
        targetValue = when {
            isListening -> 1f + (smoothRms * 0.14f)
            isSpeaking -> 1.04f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "rms_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "star_cloud_orb")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    isThinking -> 7500
                    isListening -> 10500
                    isSpeaking -> 9000
                    else -> 21000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )

    val impulseClock by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    isThinking -> 1050
                    isSpeaking -> 1250
                    isListening -> 1400
                    else -> 3400
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "impulse_clock"
    )

    val twinklePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinkle_phase"
    )

    val nebulaBreath by infiniteTransition.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 1150 else 3000,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "nebula_breath"
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val coreAccent by animateColorAsState(
        targetValue = when {
            isListening -> primary
            isThinking -> secondary
            isSpeaking -> tertiary
            else -> primary
        },
        animationSpec = spring(),
        label = "core_accent"
    )

    val (stars, filaments) = remember { buildStarCloudGraph() }
    val projX = remember(stars.size) { FloatArray(stars.size) }
    val projY = remember(stars.size) { FloatArray(stars.size) }
    val projZ = remember(stars.size) { FloatArray(stars.size) }
    val drawOrder = remember(stars.size) { Array(stars.size) { it } }
    val filamentPath = remember { Path() }
    val haloWavePath = remember { Path() }

    val interactionSource = remember { MutableInteractionSource() }
    val orbDescription = stringResource(id = R.string.cd_eliza_orb)

    Box(
        modifier = modifier
            .size(orbSize)
            .scale(rmsScale)
            .semantics { contentDescription = orbDescription }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false),
                onClick = onClick
            )
            .testTag("eliza_orb_button"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val cloudRadius = minDim * 0.36f

            val vocalCadence = when {
                isListening -> smoothRms
                isSpeaking -> (0.46f + 0.34f * abs(sin(twinklePhase * 2.4f)) + 0.20f * abs(cos(twinklePhase * 3.8f))).coerceIn(0f, 1f)
                isThinking -> 0.38f + 0.22f * abs(sin(twinklePhase * 3.1f))
                else -> 0f
            }

            // 1. Soft cosmic nebula cloud glow (no rigid border)
            val nebulaRadius = minDim * 0.50f * nebulaBreath * (1f + vocalCadence * 0.08f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreAccent.copy(alpha = 0.22f + vocalCadence * 0.22f),
                        secondary.copy(alpha = 0.14f + activityLevel * 0.11f),
                        tertiary.copy(alpha = 0.06f + vocalCadence * 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = nebulaRadius
                ),
                center = center,
                radius = nebulaRadius
            )

            // Secondary offset nebula gas swirl for organic galaxy cloud depth
            val swirlOffset = Offset(
                x = center.x + cos(orbitAngle) * cloudRadius * 0.16f,
                y = center.y + sin(orbitAngle) * cloudRadius * 0.12f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = 0.12f + vocalCadence * 0.14f),
                        Color.Transparent
                    ),
                    center = swirlOffset,
                    radius = cloudRadius * 0.95f
                ),
                center = swirlOffset,
                radius = cloudRadius * 0.95f
            )

            // 2. Expanding stardust vocal shockwave rings when speaking/listening
            if (vocalCadence > 0.06f) {
                for (ringIndex in 0 until 2) {
                    val progress = (impulseClock + ringIndex * 0.5f) % 1f
                    val ringRadius = cloudRadius * (0.78f + progress * (0.48f + vocalCadence * 0.20f))
                    val ringAlpha = (1f - progress) * (0.24f + vocalCadence * 0.36f)
                    val ringColor = if (ringIndex == 0) coreAccent else secondary
                    drawCircle(
                        color = ringColor.copy(alpha = ringAlpha.coerceIn(0f, 0.65f)),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = (1.4f - progress * 0.8f).coerceAtLeast(0.5f).dp.toPx())
                    )
                }
            }

            // 3. Project 3D star cloud onto 2D plane with gentle vocal expansion
            val rotY = orbitAngle
            val rotX = 0.32f * sin(orbitAngle * 0.65f) + 0.18f
            val cosY = cos(rotY)
            val sinY = sin(rotY)
            val cosX = cos(rotX)
            val sinX = sin(rotX)

            for (i in stars.indices) {
                val s = stars[i]
                val radialBurst = 1f + vocalCadence * (0.12f + 0.10f * sin(twinklePhase * 2.8f + s.phaseOffset))
                val sx = s.x * radialBurst
                val sy = s.y * radialBurst
                val sz = s.z * radialBurst

                val x1 = sx * cosY - sz * sinY
                val z1 = sx * sinY + sz * cosY
                val y2 = sy * cosX - z1 * sinX
                val z2 = sy * sinX + z1 * cosX

                val perspective = 2.6f / (2.6f - z2 * 0.65f)
                projX[i] = center.x + x1 * cloudRadius * perspective
                projY[i] = center.y + y2 * cloudRadius * perspective
                projZ[i] = z2
            }

            // 4. Draw glowing constellation filaments & shooting-star impulses between stars
            val voiceBridgeAlpha = ((vocalCadence * 1.2f) + (if (isThinking) 0.55f else 0f)).coerceIn(0f, 1f)
            val baseFilamentWidth = 0.85.dp.toPx()

            for (edge in filaments) {
                if (edge.isVoiceBridge && voiceBridgeAlpha < 0.08f) continue

                val x1 = projX[edge.from]
                val y1 = projY[edge.from]
                val z1 = projZ[edge.from]
                val x2 = projX[edge.to]
                val y2 = projY[edge.to]
                val z2 = projZ[edge.to]

                val avgDepth = ((z1 + z2) * 0.5f + 1f) * 0.5f
                val depthAlpha = (0.28f + avgDepth * 0.72f).coerceIn(0.20f, 1f)

                val dx = x2 - x1
                val dy = y2 - y1
                val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                val perpX = -dy / len
                val perpY = dx / len
                val cx = (x1 + x2) * 0.5f + perpX * len * edge.curveBend
                val cy = (y1 + y2) * 0.5f + perpY * len * edge.curveBend

                val filamentColor = when ((edge.from + edge.to) % 3) {
                    0 -> coreAccent
                    1 -> secondary
                    else -> tertiary
                }

                val lineAlpha = if (edge.isVoiceBridge) {
                    voiceBridgeAlpha * depthAlpha * 0.68f
                } else {
                    (0.16f + activityLevel * 0.30f + vocalCadence * 0.32f) * depthAlpha
                }

                filamentPath.reset()
                filamentPath.moveTo(x1, y1)
                filamentPath.quadraticTo(cx, cy, x2, y2)

                drawPath(
                    path = filamentPath,
                    color = filamentColor.copy(alpha = lineAlpha.coerceIn(0.04f, 0.85f)),
                    style = Stroke(
                        width = baseFilamentWidth * (0.7f + avgDepth * 0.5f + vocalCadence * 0.6f),
                        cap = StrokeCap.Round
                    )
                )

                // Starlight impulse gliding along the constellation link
                val shouldSpark = !edge.isVoiceBridge || voiceBridgeAlpha > 0.25f
                if (shouldSpark && (isActive || (edge.from + edge.to) % 3 == 0)) {
                    val t = (impulseClock + edge.pulseOffset) % 1f
                    val omt = 1f - t
                    val px = omt * omt * x1 + 2f * omt * t * cx + t * t * x2
                    val py = omt * omt * y1 + 2f * omt * t * cy + t * t * y2

                    val sparkAlpha = (0.40f + activityLevel * 0.32f + vocalCadence * 0.40f) * depthAlpha
                    val sparkSize = (1.3f + vocalCadence * 1.6f + avgDepth * 0.8f).dp.toPx()

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = sparkAlpha.coerceIn(0f, 0.95f)),
                                filamentColor.copy(alpha = (sparkAlpha * 0.72f).coerceIn(0f, 0.8f)),
                                Color.Transparent
                            ),
                            center = Offset(px, py),
                            radius = sparkSize * 2.6f
                        ),
                        center = Offset(px, py),
                        radius = sparkSize * 2.6f
                    )
                }
            }

            // 5. Draw stars back-to-front (stardust + 4-point constellation anchor stars)
            drawOrder.sortWith { a, b -> projZ[a].compareTo(projZ[b]) }

            for (idx in drawOrder) {
                val s = stars[idx]
                val sx = projX[idx]
                val sy = projY[idx]
                val sz = projZ[idx]
                val depthNorm = ((sz + 1f) * 0.5f).coerceIn(0f, 1f)

                val starColor = when (s.colorSlot) {
                    0 -> coreAccent
                    1 -> secondary
                    else -> tertiary
                }

                val twinkle = 0.5f + 0.5f * sin(twinklePhase * 2.2f + s.phaseOffset)
                val excitation = (twinkle * (0.25f + vocalCadence * 0.75f)).coerceIn(0f, 1f)
                val starAlpha = ((0.35f + depthNorm * 0.65f) * (0.55f + twinkle * 0.30f + vocalCadence * 0.35f))
                    .coerceIn(0.15f, 1f)

                if (s.isAnchor) {
                    val coreR = (1.5f + depthNorm * 1.1f + excitation * 1.1f).dp.toPx() * s.magnitude
                    val flareLen = (4.2f + depthNorm * 3.8f + vocalCadence * 7.5f + twinkle * 2.2f).dp.toPx() * s.magnitude
                    drawStarFlare(
                        center = Offset(sx, sy),
                        coreRadius = coreR,
                        flareLength = flareLen,
                        starColor = starColor,
                        alpha = starAlpha,
                        drawDiagonalRays = depthNorm > 0.55f || vocalCadence > 0.30f
                    )
                } else {
                    // Micro stardust star in the cloud
                    val dustR = (0.85f + depthNorm * 0.85f + vocalCadence * 0.65f).dp.toPx() * s.magnitude
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (starAlpha * 0.85f).coerceIn(0f, 0.9f)),
                                starColor.copy(alpha = (starAlpha * 0.45f).coerceIn(0f, 0.65f)),
                                Color.Transparent
                            ),
                            center = Offset(sx, sy),
                            radius = dustR * 3.0f
                        ),
                        center = Offset(sx, sy),
                        radius = dustR * 3.0f
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = starAlpha * 0.9f),
                        radius = dustR,
                        center = Offset(sx, sy)
                    )
                }
            }

            // 6. Subtle ethereal harmonic stardust aura when someone speaks
            if (vocalCadence > 0.04f) {
                val waveBase = cloudRadius * 1.04f
                val segments = 48
                haloWavePath.reset()
                for (step in 0..segments) {
                    val angle = (step.toFloat() / segments) * (2.0 * PI).toFloat()
                    val harmonic =
                        sin(angle * 5f + twinklePhase * 2f) * 0.5f +
                            cos(angle * 8f - twinklePhase * 3f) * 0.35f +
                            sin(angle * 13f + twinklePhase * 4f) * 0.15f
                    val r = waveBase + harmonic * minDim * (0.008f + vocalCadence * 0.036f)
                    val wx = center.x + cos(angle) * r
                    val wy = center.y + sin(angle) * r
                    if (step == 0) haloWavePath.moveTo(wx, wy) else haloWavePath.lineTo(wx, wy)
                }
                haloWavePath.close()

                drawPath(
                    path = haloWavePath,
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            coreAccent.copy(alpha = vocalCadence * 0.58f),
                            secondary.copy(alpha = vocalCadence * 0.48f),
                            tertiary.copy(alpha = vocalCadence * 0.52f),
                            coreAccent.copy(alpha = vocalCadence * 0.58f)
                        ),
                        center = center
                    ),
                    style = Stroke(width = (1.0f + vocalCadence * 1.4f).dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}
