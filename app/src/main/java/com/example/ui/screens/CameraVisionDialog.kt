package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

private const val TAG = "CameraVisionDialog"
private const val MAX_VISION_DIMENSION = 1280

@Composable
internal fun CameraVisionDialog(
    initialPrompt: String?,
    initialUseFrontCamera: Boolean,
    initialTechnicalMode: Boolean = false,
    onPickFromGallery: (() -> Unit)? = null,
    onImageCaptured: (bitmap: Bitmap, customPrompt: String?, technicalSchematicMode: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var lensFacing by remember(initialUseFrontCamera) {
        mutableIntStateOf(
            if (initialUseFrontCamera) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        )
    }
    var promptText by remember(initialPrompt) { mutableStateOf(initialPrompt.orEmpty()) }
    var technicalMode by remember(initialTechnicalMode) { mutableStateOf(initialTechnicalMode) }
    var hasBackCamera by remember { mutableStateOf(true) }
    var hasFrontCamera by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    val provider = future.get()
                    hasBackCamera = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                    hasFrontCamera = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    if (lensFacing == CameraSelector.LENS_FACING_FRONT && !hasFrontCamera && hasBackCamera) {
                        lensFacing = CameraSelector.LENS_FACING_BACK
                    } else if (lensFacing == CameraSelector.LENS_FACING_BACK && !hasBackCamera && hasFrontCamera) {
                        lensFacing = CameraSelector.LENS_FACING_FRONT
                    }
                    if (!hasBackCamera && !hasFrontCamera) {
                        cameraError = "Nenhuma câmera disponível neste dispositivo."
                    }
                    cameraProvider = provider
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to obtain CameraProvider", e)
                    cameraError = "Não foi possível inicializar a câmera: ${e.localizedMessage ?: "erro"}"
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    DisposableEffect(cameraProvider, lensFacing, lifecycleOwner) {
        val provider = cameraProvider
        if (provider != null && (hasBackCamera || hasFrontCamera)) {
            try {
                cameraError = null
                torchEnabled = false
                provider.unbindAll()

                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()

                val preview = Preview.Builder().build().also { p ->
                    p.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    capture
                )
                boundCamera = camera
                imageCapture = capture
                hasFlashUnit = camera.cameraInfo.hasFlashUnit() && lensFacing == CameraSelector.LENS_FACING_BACK
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind camera use cases", e)
                cameraError = "Não foi possível abrir esta câmera."
                boundCamera = null
                imageCapture = null
                hasFlashUnit = false
            }
        }
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProvider?.unbindAll() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            if (cameraError == null) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Jarvis scanning target reticle overlay
                val reticleColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val boxSize = minOf(size.width, size.height) * 0.62f
                    val left = (size.width - boxSize) / 2f
                    val top = (size.height - boxSize) / 2.25f
                    val right = left + boxSize
                    val bottom = top + boxSize
                    val corner = boxSize * 0.14f
                    val stroke = 3.dp.toPx()

                    // Top-left
                    drawLine(reticleColor, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
                    drawLine(reticleColor, Offset(left, top), Offset(left, top + corner), stroke, StrokeCap.Round)
                    // Top-right
                    drawLine(reticleColor, Offset(right, top), Offset(right - corner, top), stroke, StrokeCap.Round)
                    drawLine(reticleColor, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(reticleColor, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
                    drawLine(reticleColor, Offset(left, bottom), Offset(left, bottom - corner), stroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(reticleColor, Offset(right, bottom), Offset(right - corner, bottom), stroke, StrokeCap.Round)
                    drawLine(reticleColor, Offset(right, bottom), Offset(right, bottom - corner), stroke, StrokeCap.Round)
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ElizaGlassFillElevated,
                    border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Text(
                        text = cameraError.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }

            // Top HUD bar
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ElizaGlassFillElevated.copy(alpha = 0.84f),
                border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (technicalMode) {
                                stringResource(R.string.camera_vision_title_technical)
                            } else {
                                stringResource(R.string.camera_vision_title)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (technicalMode) {
                                "Raio-X · Componentes, pinagem e esquemático"
                            } else if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                                "Câmera Frontal · Aponte para o objeto"
                            } else {
                                "Câmera Traseira · Aponte para o objeto"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (technicalMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (hasFlashUnit) {
                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("camera_torch_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                    contentDescription = stringResource(R.string.camera_vision_flash),
                                    tint = if (torchEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        if (hasFrontCamera && hasBackCamera) {
                            IconButton(
                                onClick = {
                                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("camera_switch_lens_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Cameraswitch,
                                    contentDescription = stringResource(R.string.camera_vision_switch_lens),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("camera_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Bottom Liquid Glass Control Deck
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = ElizaGlassFillElevated.copy(alpha = 0.90f),
                border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        data class VisionPreset(
                            val label: String,
                            val prompt: String,
                            val isTechnical: Boolean
                        )
                        val presets = listOf(
                            VisionPreset(
                                label = "Raio-X & Esquemático",
                                prompt = "Analise esta placa/objeto em detalhes: identifique cada componente, como funciona, especificações, pinagem e gere o esquemático em blocos.",
                                isTechnical = true
                            ),
                            VisionPreset(
                                label = "Pinagem / Ligações",
                                prompt = "Mapeie os pinos, barramentos (GPIO, I2C, SPI, UART, alimentação) e como fazer as ligações com segurança.",
                                isTechnical = true
                            ),
                            VisionPreset(
                                label = "Identificar objeto",
                                prompt = "Identifique este objeto, marca ou tipo e para que serve.",
                                isTechnical = false
                            ),
                            VisionPreset(
                                label = "Ler texto / rótulo",
                                prompt = "Leia e explique todo texto, rótulo ou código visível neste objeto.",
                                isTechnical = false
                            )
                        )
                        presets.forEach { preset ->
                            LiquidGlassPill(
                                label = preset.label,
                                selected = (promptText == preset.prompt) || (preset.label == "Raio-X & Esquemático" && technicalMode && promptText.isBlank()),
                                accentColor = if (preset.isTechnical) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                onClick = {
                                    promptText = preset.prompt
                                    technicalMode = preset.isTechnical
                                }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        placeholder = {
                            Text(
                                text = "Pergunta específica sobre o objeto (opcional)…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = CircleShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ElizaGlassFill,
                            unfocusedContainerColor = ElizaGlassFill
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("camera_prompt_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onPickFromGallery != null) {
                            Surface(
                                onClick = onPickFromGallery,
                                shape = CircleShape,
                                color = ElizaGlassFill,
                                border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("camera_gallery_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PhotoLibrary,
                                        contentDescription = stringResource(R.string.camera_vision_gallery),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.camera_vision_gallery),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val capture = imageCapture
                                if (capture == null || isCapturing) return@Button
                                isCapturing = true
                                val isFront = lensFacing == CameraSelector.LENS_FACING_FRONT
                                capture.takePicture(
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val bitmap = try {
                                                imageProxyToUprightBitmap(image, mirrorHorizontal = isFront)
                                            } finally {
                                                image.close()
                                            }
                                            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                                            isCapturing = false
                                            if (bitmap != null) {
                                                onImageCaptured(
                                                    bitmap,
                                                    promptText.trim().ifBlank { null },
                                                    technicalMode
                                                )
                                            } else {
                                                cameraError = "Não foi possível processar a foto capturada."
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            Log.e(TAG, "Image capture failed", exception)
                                            isCapturing = false
                                            cameraError = "Falha ao capturar imagem da câmera."
                                        }
                                    }
                                )
                            },
                            enabled = imageCapture != null && !isCapturing && cameraError == null,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (technicalMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                contentColor = if (technicalMode) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .minimumInteractiveComponentSize()
                                .testTag("camera_capture_button")
                        ) {
                            if (isCapturing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = if (technicalMode) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Capturando…")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CenterFocusStrong,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (technicalMode) {
                                        stringResource(R.string.camera_vision_capture_technical)
                                    } else {
                                        stringResource(R.string.camera_vision_capture)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun imageProxyToUprightBitmap(
    imageProxy: ImageProxy,
    mirrorHorizontal: Boolean
): Bitmap? {
    val decoded: Bitmap? = when (imageProxy.format) {
        ImageFormat.JPEG -> {
            val buffer = imageProxy.planes.firstOrNull()?.buffer ?: return null
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }

        ImageFormat.YUV_420_888 -> {
            yuv420ToBitmap(imageProxy)
        }

        else -> {
            runCatching { imageProxy.toBitmap() }.getOrNull()
        }
    }
    val rawBitmap = decoded ?: return null

    val rotation = imageProxy.imageInfo.rotationDegrees.toFloat()
    val matrix = Matrix().apply {
        if (rotation != 0f) {
            postRotate(rotation)
        }
        if (mirrorHorizontal) {
            postScale(-1f, 1f)
        }
    }

    val upright = if (rotation != 0f || mirrorHorizontal) {
        Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            .also { created -> if (created !== rawBitmap) rawBitmap.recycle() }
    } else {
        rawBitmap
    }

    val longest = maxOf(upright.width, upright.height)
    if (longest <= MAX_VISION_DIMENSION) {
        return upright
    }
    val scale = MAX_VISION_DIMENSION.toFloat() / longest.toFloat()
    val targetW = (upright.width * scale).roundToInt().coerceAtLeast(1)
    val targetH = (upright.height * scale).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(upright, targetW, targetH, true).also { scaled ->
        if (scaled !== upright) upright.recycle()
    }
}

private fun yuv420ToBitmap(imageProxy: ImageProxy): Bitmap? {
    if (imageProxy.planes.size < 3) return null
    val yBuffer = imageProxy.planes[0].buffer
    val uBuffer = imageProxy.planes[1].buffer
    val vBuffer = imageProxy.planes[2].buffer
    val ySize = yBuffer.remaining()
    val uSize = uBuffer.remaining()
    val vSize = vBuffer.remaining()
    val nv21 = ByteArray(ySize + uSize + vSize)
    yBuffer.get(nv21, 0, ySize)
    vBuffer.get(nv21, ySize, vSize)
    uBuffer.get(nv21, ySize + vSize, uSize)

    val yuvImage = YuvImage(nv21, ImageFormat.NV21, imageProxy.width, imageProxy.height, null)
    val out = ByteArrayOutputStream()
    yuvImage.compressToJpeg(Rect(0, 0, imageProxy.width, imageProxy.height), 90, out)
    val bytes = out.toByteArray()
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}
