package com.tailgunnerx.betterocr.ui.screens

import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.util.UUID

@Composable
fun CameraCaptureScreen(
    onCaptured: (uri: Uri, cropToFrame: Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var cropToFrame by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        future.addListener(
            {
                runCatching {
                    val provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture
                    )
                    imageCapture = capture
                    boundCamera = camera
                }.onFailure { err ->
                    cameraError = err.message ?: "Camera unavailable on this display."
                }
            },
            executor
        )
        onDispose {
            runCatching { future.get().unbindAll() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (cameraError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Camera unavailable: $cameraError",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = "On Samsung DeX, drag & drop images directly into the scanner window.",
                    color = Color.LightGray,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            // Alignment guide frame — crops out desk/background clutter when enabled
            if (cropToFrame) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val frameW = size.width * 0.72f
                    val frameH = size.height * 0.62f
                    val left = (size.width - frameW) / 2f
                    val top = (size.height - frameH) / 2f
                    val mask = Color.Black.copy(alpha = 0.48f)

                    drawRect(mask, Offset.Zero, Size(size.width, top))
                    drawRect(mask, Offset(0f, top + frameH), Size(size.width, size.height - (top + frameH)))
                    drawRect(mask, Offset(0f, top), Size(left, frameH))
                    drawRect(mask, Offset(left + frameW, top), Size(size.width - (left + frameW), frameH))

                    drawRect(
                        color = Color(0xFF4C90F0),
                        topLeft = Offset(left, top),
                        size = Size(frameW, frameH),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.65f)) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close camera", tint = Color.White)
                }
            }

            Surface(
                onClick = { cropToFrame = !cropToFrame },
                shape = RoundedCornerShape(6.dp),
                color = if (cropToFrame) Color(0xFF2D72D2) else Color.Black.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.CropFree, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (cropToFrame) "Frame crop: On" else "Full frame",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.65f)) {
                IconButton(
                    onClick = {
                        torchOn = !torchOn
                        boundCamera?.cameraControl?.enableTorch(torchOn)
                    }
                ) {
                    Icon(
                        if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = "Toggle flash",
                        tint = Color.White
                    )
                }
            }
        }

        if (cameraError == null) {
            FloatingActionButton(
                onClick = {
                    val cap = imageCapture ?: return@FloatingActionButton
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val file = File(dir, "cap_${UUID.randomUUID()}.jpg")
                    val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
                    cap.takePicture(
                        outputOptions,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                onCaptured(Uri.fromFile(file), cropToFrame)
                            }

                            override fun onError(exception: ImageCaptureException) {
                                cameraError = exception.message
                            }
                        }
                    )
                },
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp)
                    .size(72.dp)
            ) {
                Icon(Icons.Default.Camera, contentDescription = "Capture document", modifier = Modifier.size(32.dp))
            }
        }
    }
}
