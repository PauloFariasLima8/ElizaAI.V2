package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated
import com.example.ui.theme.ElizaGlassHighlight
import com.example.ui.theme.ElizaGlassRimSoft
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private data class BgStarSeed(
    val baseX: Float,
    val baseY: Float,
    val ampX: Float,
    val ampY: Float,
    val freqX: Float,
    val freqY: Float,
    val phase: Float,
    val colorSlot: Int,
    val radiusDp: Float,
    val isConstellationStar: Boolean
)

private fun buildBackgroundStarCloud(): List<BgStarSeed> = List(44) { index ->
    // Golden-ratio quasi-random star cloud coverage across full viewport
    val u = ((index * 0.6180339887f) + 0.07f) % 1.0f
    val v = ((index + 0.45f) / 44f)
    val isAnchor = index < 20
    BgStarSeed(
        baseX = 0.04f + u * 0.92f,
        baseY = 0.04f + v * 0.92f,
        ampX = 0.018f + (index % 4) * 0.009f,
        ampY = 0.016f + ((index + 2) % 4) * 0.008f,
        freqX = 1f + (index % 3),
        freqY = 1f + ((index + 1) % 3),
        phase = index * 0.77f,
        colorSlot = index % 3,
        radiusDp = if (isAnchor) 1.5f + (index % 3) * 0.45f else 0.75f + (index % 3) * 0.28f,
        isConstellationStar = isAnchor
    )
}

@Composable
fun SpatialMeshBackground(
    modifier: Modifier = Modifier,
    voiceEnergy: Float = 0f,
    isNeuralActive: Boolean = false,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val smoothEnergy by animateFloatAsState(
        targetValue = (if (isNeuralActive) maxOf(voiceEnergy.coerceIn(0f, 1f), 0.28f) else 0f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "bg_voice_energy"
    )

    val transition = rememberInfiniteTransition(label = "spatial_mesh_bg")
    val drift by transition.animateFloat(
        initialValue = -0.06f,
        targetValue = 0.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mesh_drift"
    )
    val glowScale by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mesh_scale"
    )
    val neuralCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "neural_cycle"
    )
    val sparkProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isNeuralActive) 1800 else 3800,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "neural_spark"
    )

    val starSeeds = remember { buildBackgroundStarCloud() }
    val posX = remember(starSeeds.size) { FloatArray(starSeeds.size) }
    val posY = remember(starSeeds.size) { FloatArray(starSeeds.size) }
    val linkPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                val topRightCenter = Offset(size.width * (0.84f + drift), size.height * (0.09f - drift * 0.5f))
                val midLeftCenter = Offset(size.width * (0.14f - drift), size.height * (0.44f + drift))
                val bottomCenter = Offset(size.width * (0.70f + drift * 0.6f), size.height * (0.87f - drift * 0.4f))

                // Top-right cool Apple spatial cyan-sapphire ambient bloom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.14f + smoothEnergy * 0.12f),
                            primary.copy(alpha = 0.04f + smoothEnergy * 0.04f),
                            Color.Transparent
                        ),
                        center = topRightCenter,
                        radius = size.maxDimension * 0.60f * glowScale
                    ),
                    center = topRightCenter,
                    radius = size.maxDimension * 0.60f * glowScale
                )
                // Mid-left iridescent violet-indigo depth bloom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondary.copy(alpha = 0.13f + smoothEnergy * 0.10f),
                            secondary.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = midLeftCenter,
                        radius = size.maxDimension * 0.56f * glowScale
                    ),
                    center = midLeftCenter,
                    radius = size.maxDimension * 0.56f * glowScale
                )
                // Subtle lower aurora mint glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tertiary.copy(alpha = 0.08f + smoothEnergy * 0.07f),
                            Color.Transparent
                        ),
                        center = bottomCenter,
                        radius = size.maxDimension * 0.46f * glowScale
                    ),
                    center = bottomCenter,
                    radius = size.maxDimension * 0.46f * glowScale
                )

                // Voice-reactive acoustic pulse originating from upper-center assistant stage
                if (smoothEnergy > 0.08f) {
                    val waveOrigin = Offset(size.width * 0.5f, size.height * 0.24f)
                    val pulseR = size.maxDimension * (0.14f + sparkProgress * 0.72f)
                    drawCircle(
                        color = primary.copy(alpha = (1f - sparkProgress) * smoothEnergy * 0.18f),
                        radius = pulseR,
                        center = waveOrigin,
                        style = Stroke(width = (1.2f + smoothEnergy * 1.4f).dp.toPx())
                    )
                }

                // Compute drifting positions of background stars
                val excitationShift = smoothEnergy * 0.014f
                for (i in starSeeds.indices) {
                    val s = starSeeds[i]
                    val xRatio = s.baseX + sin(neuralCycle * s.freqX + s.phase) * (s.ampX + excitationShift)
                    val yRatio = s.baseY + cos(neuralCycle * s.freqY + s.phase * 1.3f) * (s.ampY + excitationShift)
                    posX[i] = xRatio * size.width
                    posY[i] = yRatio * size.height
                }

                // Dynamic constellation filaments between anchor stars (reach expands with voice!)
                val maxLinkDist = size.minDimension * (0.33f + smoothEnergy * 0.12f)
                val maxLinkDistSq = maxLinkDist * maxLinkDist
                val baseStroke = 0.85.dp.toPx()

                for (i in starSeeds.indices) {
                    if (!starSeeds[i].isConstellationStar) continue
                    val x1 = posX[i]
                    val y1 = posY[i]
                    for (j in i + 1 until starSeeds.size) {
                        if (!starSeeds[j].isConstellationStar) continue
                        val x2 = posX[j]
                        val y2 = posY[j]
                        val dx = x2 - x1
                        val dy = y2 - y1
                        val distSq = dx * dx + dy * dy
                        if (distSq > maxLinkDistSq) continue

                        val dist = sqrt(distSq).coerceAtLeast(1f)
                        val proximity = 1f - (dist / maxLinkDist)
                        val linkColor = when ((i + j) % 3) {
                            0 -> primary
                            1 -> secondary
                            else -> tertiary
                        }

                        val linkAlpha = proximity * (0.14f + smoothEnergy * 0.30f)
                        val perpX = -dy / dist
                        val perpY = dx / dist
                        val bend = if ((i + j) % 2 == 0) 0.10f else -0.10f
                        val cx = (x1 + x2) * 0.5f + perpX * dist * bend
                        val cy = (y1 + y2) * 0.5f + perpY * dist * bend

                        linkPath.reset()
                        linkPath.moveTo(x1, y1)
                        linkPath.quadraticTo(cx, cy, x2, y2)

                        drawPath(
                            path = linkPath,
                            color = linkColor.copy(alpha = linkAlpha.coerceIn(0f, 0.55f)),
                            style = Stroke(
                                width = baseStroke * (0.6f + proximity * 0.55f + smoothEnergy * 0.6f),
                                cap = StrokeCap.Round
                            )
                        )

                        // Traveling shooting-star spark along active constellation bridges
                        if (proximity > 0.25f && ((i + j) % 2 == 0 || smoothEnergy > 0.18f)) {
                            val t = (sparkProgress + ((i * 11 + j * 19) % 100) / 100f) % 1f
                            val omt = 1f - t
                            val sx = omt * omt * x1 + 2f * omt * t * cx + t * t * x2
                            val sy = omt * omt * y1 + 2f * omt * t * cy + t * t * y2
                            val sparkAlpha = proximity * (0.30f + smoothEnergy * 0.60f)
                            val sparkRadius = (1.3f + smoothEnergy * 1.4f).dp.toPx()

                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = sparkAlpha.coerceIn(0f, 0.90f)),
                                        linkColor.copy(alpha = (sparkAlpha * 0.7f).coerceIn(0f, 0.68f)),
                                        Color.Transparent
                                    ),
                                    center = Offset(sx, sy),
                                    radius = sparkRadius * 2.6f
                                ),
                                center = Offset(sx, sy),
                                radius = sparkRadius * 2.6f
                            )
                        }
                    }
                }

                // Draw twinkling stars & 4-point celestial flares
                for (i in starSeeds.indices) {
                    val s = starSeeds[i]
                    val centerPt = Offset(posX[i], posY[i])
                    val starColor = when (s.colorSlot) {
                        0 -> primary
                        1 -> secondary
                        else -> tertiary
                    }
                    val twinkle = 0.5f + 0.5f * sin(neuralCycle * 5f + s.phase)
                    val starAlpha = (0.26f + twinkle * 0.28f + smoothEnergy * 0.44f).coerceIn(0f, 0.95f)
                    val r = (s.radiusDp + smoothEnergy * 0.95f).dp.toPx()

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (starAlpha * 0.6f).coerceIn(0f, 0.8f)),
                                starColor.copy(alpha = starAlpha * 0.48f),
                                Color.Transparent
                            ),
                            center = centerPt,
                            radius = r * 3.6f
                        ),
                        center = centerPt,
                        radius = r * 3.6f
                    )

                    if (s.isConstellationStar) {
                        val rayLen = r * (2.6f + twinkle * 1.4f + smoothEnergy * 2.4f)
                        val rayStroke = (r * 0.45f).coerceAtLeast(0.75f)
                        val rayAlpha = (starAlpha * 0.72f).coerceIn(0f, 0.85f)
                        drawLine(
                            color = starColor.copy(alpha = rayAlpha),
                            start = Offset(centerPt.x - rayLen, centerPt.y),
                            end = Offset(centerPt.x + rayLen, centerPt.y),
                            strokeWidth = rayStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = starColor.copy(alpha = rayAlpha),
                            start = Offset(centerPt.x, centerPt.y - rayLen),
                            end = Offset(centerPt.x, centerPt.y + rayLen),
                            strokeWidth = rayStroke,
                            cap = StrokeCap.Round
                        )
                    }

                    drawCircle(
                        color = Color.White.copy(alpha = (starAlpha * 0.85f).coerceIn(0f, 0.95f)),
                        radius = r * 0.72f,
                        center = centerPt
                    )
                }
            },
        contentAlignment = contentAlignment,
        content = content
    )
}

@Composable
fun liquidGlassBorder(
    accentColor: Color? = null,
    width: Dp = 1.dp
): BorderStroke {
    val startColor = accentColor?.copy(alpha = 0.55f) ?: ElizaGlassHighlight
    val midColor = accentColor?.copy(alpha = 0.20f) ?: ElizaGlassRimSoft
    val endColor = accentColor?.copy(alpha = 0.35f) ?: ElizaGlassRimSoft.copy(alpha = 0.5f)
    return BorderStroke(
        width = width,
        brush = Brush.linearGradient(
            colors = listOf(startColor, midColor, endColor)
        )
    )
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    elevated: Boolean = false,
    accentBorder: Color? = null,
    tintColor: Color? = null,
    shadowElevation: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val fillColor = tintColor ?: if (elevated) ElizaGlassFillElevated else ElizaGlassFill
    Surface(
        modifier = modifier,
        shape = shape,
        color = fillColor,
        border = liquidGlassBorder(accentColor = accentBorder),
        shadowElevation = shadowElevation
    ) {
        Column(content = content)
    }
}

@Composable
fun LiquidGlassPill(
    label: String,
    selected: Boolean = false,
    icon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            accentColor.copy(alpha = 0.20f)
        } else {
            ElizaGlassFill
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glass_pill_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            accentColor
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glass_pill_fg"
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
    } else {
        Modifier
    }

    Surface(
        modifier = modifier.then(interactiveModifier),
        shape = CircleShape,
        color = containerColor,
        border = liquidGlassBorder(accentColor = if (selected) accentColor else null),
        shadowElevation = if (selected) 4.dp else 1.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

data class DockNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val selected: Boolean,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
fun ExpressiveFloatingDock(
    items: List<DockNavItem>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = ElizaGlassFillElevated.copy(alpha = 0.90f),
            border = liquidGlassBorder(width = 1.dp),
            shadowElevation = 14.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items.forEach { item ->
                    DockCapsuleButton(item = item)
                }
            }
        }
    }
}

@Composable
private fun DockCapsuleButton(
    item: DockNavItem
) {
    val bgColor by animateColorAsState(
        targetValue = if (item.selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        } else {
            Color.Transparent
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dock_item_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (item.selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dock_item_fg"
    )
    val horizontalPad by animateDpAsState(
        targetValue = if (item.selected) 20.dp else 16.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dock_item_pad"
    )
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        shape = CircleShape,
        color = bgColor,
        border = if (item.selected) {
            liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary, width = 0.9.dp)
        } else {
            null
        },
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = item.onClick
            )
            .testTag(item.testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPad, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                contentDescription = item.label,
                tint = fgColor,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                color = fgColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun GlassNavigationRail(
    items: List<DockNavItem>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(start = 12.dp, top = 16.dp, bottom = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = ElizaGlassFillElevated.copy(alpha = 0.88f),
            border = liquidGlassBorder(),
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items.forEach { item ->
                    val bgColor by animateColorAsState(
                        targetValue = if (item.selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "rail_bg"
                    )
                    val fgColor by animateColorAsState(
                        targetValue = if (item.selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "rail_fg"
                    )

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = bgColor,
                        border = if (item.selected) {
                            liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(onClick = item.onClick)
                            .testTag(item.testTag)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.label,
                                tint = fgColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = fgColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RowScope.SpacerWeight() {
    Spacer(modifier = Modifier.weight(1f))
}
