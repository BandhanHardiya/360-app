package com.spherestudio.pano360.capture

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.spherestudio.pano360.sensors.OrientationSample
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.atan

data class CameraFov(
    val horizontalDeg: Float = 64f,
    val verticalDeg: Float = 48f
)

/**
 * Wraps CameraX Preview + ImageCapture with Camera2Interop AE/AWB locking
 * so brightness and color temperature stay uniform across all sphere frames.
 */
class CameraCaptureManager(
    private val context: Context,
    private val sessionStorage: SessionStorage
) {
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var boundCamera: Camera? = null

    var estimatedFov: CameraFov = CameraFov()
        private set

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onReady: (CameraFov) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(94)
                    .build()
                imageCapture = capture

                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )
                boundCamera = camera
                estimatedFov = readCameraFov(camera)
                onReady(estimatedFov)
            } catch (t: Throwable) {
                Log.e("CameraCaptureManager", "Failed to bind CameraX", t)
                onError(t)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun setExposureAndWhiteBalanceLock(locked: Boolean): Boolean {
        val camera = boundCamera ?: return false
        return runCatching {
            val control = Camera2CameraControl.from(camera.cameraControl)
            val options = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, locked)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, locked)
                .build()
            control.captureRequestOptions = options
            true
        }.getOrDefault(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun readCameraFov(camera: Camera): CameraFov {
        return runCatching {
            val info = Camera2CameraInfo.from(camera.cameraInfo)
            val focalLengths = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            val sensorSize = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (focalLengths != null && focalLengths.isNotEmpty() && sensorSize != null) {
                val f = focalLengths[0].coerceAtLeast(1f)
                val hfov = (2.0 * atan((sensorSize.width / (2.0 * f))) * 180.0 / PI).toFloat()
                val vfov = (2.0 * atan((sensorSize.height / (2.0 * f))) * 180.0 / PI).toFloat()
                CameraFov(
                    horizontalDeg = hfov.coerceIn(40f, 95f),
                    verticalDeg = vfov.coerceIn(30f, 80f)
                )
            } else {
                CameraFov()
            }
        }.getOrDefault(CameraFov())
    }

    suspend fun captureFrame(
        sessionId: String,
        targetId: String,
        pose: OrientationSample,
        aeLocked: Boolean,
        awbLocked: Boolean
    ): CapturedFrameMetadata {
        val capture = imageCapture ?: error("ImageCapture is not bound")
        val timestamp = System.currentTimeMillis()
        val tempFile = File(sessionStorage.getSessionDir(sessionId), "tmp_${targetId}_$timestamp.jpg")

        suspendCancellableCoroutine { cont ->
            val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
            capture.takePicture(
                outputOptions,
                cameraExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(exception)
                    }
                }
            )
        }

        val fileName = "frame_${targetId}_$timestamp.jpg"
        val (_, dims) = sessionStorage.normalizeAndStoreFrame(
            sessionId = sessionId,
            rawImageFile = tempFile,
            targetFileName = fileName,
            maxLongEdgePx = 2000
        )

        return CapturedFrameMetadata(
            frameId = "${targetId}_$timestamp",
            targetId = targetId,
            fileName = fileName,
            yawDeg = pose.yawDeg,
            pitchDeg = pose.pitchDeg,
            rollDeg = pose.rollDeg,
            horizontalFovDeg = estimatedFov.horizontalDeg,
            verticalFovDeg = estimatedFov.verticalDeg,
            widthPx = dims.first,
            heightPx = dims.second,
            timestampMs = timestamp,
            aeLocked = aeLocked,
            awbLocked = awbLocked
        )
    }

    fun release() {
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
    }
}
