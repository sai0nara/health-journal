package com.example.healthjournal.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.healthjournal.R
import com.example.healthjournal.media.MlKitBarcodeAnalyzer
import java.util.concurrent.Executors

/**
 * In-sheet barcode scanner supporting lazy `CAMERA` permission rationale,
 * CameraX live preview + bundled ML Kit EAN/UPC analysis, haptic confirmation
 * on decode, and test seams for deterministic Compose UI verification.
 */
@Composable
fun BarcodeScannerContent(
    onBarcodeDetected: (String) -> Unit,
    onClose: () -> Unit,
    initialCameraPermissionGranted: Boolean? = null,
    onRequestPermissionOverride: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    cameraPreviewContent: (@Composable (onBarcodeDetected: (String) -> Unit) -> Unit)? = null,
    hapticFeedback: HapticFeedback = LocalHapticFeedback.current
) {
    val context = LocalContext.current

    var hasCameraPermission by remember(initialCameraPermissionGranted) {
        mutableStateOf(
            initialCameraPermissionGranted ?: (
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                )
        )
    }

    val requestPermissionAction = rememberCameraPermissionAction(
        onRequestPermissionOverride = onRequestPermissionOverride,
        onResult = { granted -> hasCameraPermission = granted }
    )

    val handleDecoded: (String) -> Unit = { code ->
        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        onBarcodeDetected(code)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.eat_diary_barcode_scanner_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )

        if (!hasCameraPermission) {
            Text(
                text = stringResource(R.string.eat_diary_camera_permission_rationale),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("barcode_permission_rationale")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = requestPermissionAction,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("barcode_request_permission_btn")
                ) {
                    Text(stringResource(R.string.eat_diary_camera_permission_grant))
                }
            }
        } else {
            Text(
                text = stringResource(R.string.eat_diary_barcode_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (cameraPreviewContent != null) {
                cameraPreviewContent(handleDecoded)
            } else {
                CameraXBarcodePreview(onBarcodeDetected = handleDecoded)
            }
        }

        OutlinedButton(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("barcode_scanner_close_btn")
        ) {
            Text(stringResource(R.string.eat_diary_camera_back_manual))
        }
    }
}

@Composable
private fun CameraXBarcodePreview(
    onBarcodeDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember(onBarcodeDetected) {
        MlKitBarcodeAnalyzer { raw ->
            mainExecutor.execute { onBarcodeDetected(raw) }
        }
    }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    DisposableEffect(lifecycleOwner, previewViewRef) {
        val previewView = previewViewRef
        var cameraProvider: ProcessCameraProvider? = null
        if (previewView != null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    runCatching {
                        val provider = future.get()
                        cameraProvider = provider
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { it.setAnalyzer(analysisExecutor, analyzer) }
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    }
                },
                mainExecutor
            )
        }
        onDispose {
            runCatching { cameraProvider?.unbindAll() }
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .testTag("barcode_camera_preview"),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).also { previewViewRef = it }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun rememberCameraPermissionAction(
    onRequestPermissionOverride: ((onResult: (Boolean) -> Unit) -> Unit)?,
    onResult: (Boolean) -> Unit
): () -> Unit {
    if (onRequestPermissionOverride != null) {
        return { onRequestPermissionOverride(onResult) }
    }
    if (LocalActivityResultRegistryOwner.current == null) {
        return {}
    }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onResult(granted)
    }
    return { launcher.launch(Manifest.permission.CAMERA) }
}
