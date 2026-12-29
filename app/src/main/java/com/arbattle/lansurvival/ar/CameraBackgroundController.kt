package com.arbattle.lansurvival.ar

import android.content.Context
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.arbattle.lansurvival.core.PerformanceProfile
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Always-on CameraX live feed + real-time frame analyzer for AR BATTLE: LAN SURVIVAL.
 * Keeps the rear camera open continuously during gameplay and feeds frames to
 * [CameraTargetDetector] on a dedicated background thread (320x240 keep-latest,
 * smooth even on Redmi A2 / Helio G36).
 */
class CameraBackgroundController(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var analysisExecutor: ExecutorService? = null
    private var started = false

    fun start(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        analyzer: ImageAnalysis.Analyzer? = null,
        onError: ((String) -> Unit)? = null
    ) {
        if (started) return
        // COMPATIBLE (TextureView) composites cleanly behind translucent GLSurfaceView on PowerVR GE8320
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val cameraProvider = future.get()
                provider = cameraProvider

                val previewSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(PerformanceProfile.cameraWidth, PerformanceProfile.cameraHeight),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()

                val preview = Preview.Builder()
                    .setResolutionSelector(previewSelector)
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }

                cameraProvider.unbindAll()

                if (analyzer != null) {
                    val executor = Executors.newSingleThreadExecutor { r ->
                        Thread(r, "cam-target-analyzer").apply { isDaemon = true }
                    }
                    analysisExecutor = executor

                    val analysisSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(320, 240),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build()
                        .also { it.setAnalyzer(executor, analyzer) }

                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageAnalysis
                    )
                } else {
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview
                    )
                }
                started = true
            } catch (t: Throwable) {
                onError?.invoke(t.message ?: "Camera unavailable")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        try {
            provider?.unbindAll()
        } catch (_: Throwable) {
        }
        try {
            analysisExecutor?.shutdownNow()
        } catch (_: Throwable) {
        }
        analysisExecutor = null
        started = false
    }
}
