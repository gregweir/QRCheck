package com.tartanleaf.qrcheck

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CameraScan(private val activity: MainActivity) {
    private val worker = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var generation = 0

    fun start(surface: PreviewView, onReady: () -> Unit, onError: () -> Unit, onDecoded: (String) -> Unit) {
        stop()
        val session = generation
        val main = ContextCompat.getMainExecutor(activity)
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if (session != generation) return@addListener
            try {
                val cameraProvider = future.get()
                val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                    .firstOrNull(cameraProvider::hasCamera)
                if (selector == null) {
                    onError()
                    return@addListener
                }
                val rotation = surface.display?.rotation ?: android.view.Surface.ROTATION_0
                val live = Preview.Builder().setTargetRotation(rotation).build()
                live.setSurfaceProvider(surface.surfaceProvider)
                val decode = ImageAnalysis.Builder()
                    .setTargetRotation(rotation)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                val decoder = QrDecoder()
                val delivered = AtomicBoolean(false)
                decode.setAnalyzer(worker) { image ->
                    try {
                        if (!delivered.get()) {
                            val plane = image.planes[0]
                            val payload = decoder.decode(plane.buffer, image.width, image.height,
                                plane.rowStride, plane.pixelStride)
                            if (payload != null && delivered.compareAndSet(false, true)) {
                                main.execute {
                                    if (session == generation && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                        onDecoded(payload)
                                    } else {
                                        delivered.set(false)
                                    }
                                }
                            }
                        }
                    } finally {
                        image.close()
                    }
                }
                provider = cameraProvider
                preview = live
                analysis = decode
                cameraProvider.bindToLifecycle(activity as LifecycleOwner, selector, live, decode)
                onReady()
            } catch (_: ExecutionException) {
                stop()
                onError()
            } catch (_: RuntimeException) {
                stop()
                onError()
            }
        }, main)
    }

    fun stop() {
        generation++
        analysis?.clearAnalyzer()
        val useCases = listOfNotNull(preview, analysis)
        if (useCases.isNotEmpty()) provider?.unbind(*useCases.toTypedArray())
        preview = null
        analysis = null
    }

    fun close() {
        stop()
        worker.shutdown()
    }
}
