package com.example.ui.components

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RawRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R

@Composable
fun ElizaOrb(
    isListening: Boolean,
    isThinking: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    orbSize: Dp,
    onClick: () -> Unit,
    featherEdges: Boolean = false,
    modifier: Modifier = Modifier
) {
    val rmsScale by animateFloatAsState(
        targetValue = if (isListening) 1f + (rmsLevel * 0.12f) else 1f,
        animationSpec = spring(),
        label = "rms_scale"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val backdropColor = MaterialTheme.colorScheme.background

    val featherModifier = if (featherEdges) {
        Modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to backdropColor.copy(alpha = 0.85f),
                        0.68f to backdropColor.copy(alpha = 0.55f),
                        0.98f to Color.Transparent,
                        radius = size.maxDimension * 0.52f
                    )
                )
                drawContent()
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color.Black,
                        0.76f to Color.Black,
                        0.98f to Color.Transparent,
                        radius = size.maxDimension * 0.52f
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(width = orbSize * 1.3f, height = orbSize)
            .scale(rmsScale)
            .then(featherModifier)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false),
                onClick = onClick
            )
            .testTag("eliza_orb_button"),
        contentAlignment = Alignment.Center
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            AnimatedGifView(
                rawResId = R.raw.eliza_giphy,
                contentDescription = stringResource(id = R.string.cd_eliza_orb),
                backgroundColor = if (featherEdges) backdropColor.copy(alpha = 0.65f) else Color.Transparent,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_eliza_giphy_static),
                contentDescription = stringResource(id = R.string.cd_eliza_orb),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
@Composable
private fun AnimatedGifView(
    @RawRes rawResId: Int,
    contentDescription: String,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                this.contentDescription = contentDescription
                if (backgroundColor == Color.Transparent) {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
            }
        },
        update = { imageView ->
            if (imageView.tag != rawResId) {
                imageView.tag = rawResId
                val source = ImageDecoder.createSource(imageView.resources, rawResId)
                val drawable = ImageDecoder.decodeDrawable(source)
                imageView.setImageDrawable(drawable)
                (drawable as? Animatable)?.start()
            }
        }
    )
}
